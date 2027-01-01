package com.sappho.audiobooks.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.KeyStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // Plain prefs for non-sensitive data that must survive app updates
    private val plainPrefs: SharedPreferences =
        context.getSharedPreferences("sappho_prefs", Context.MODE_PRIVATE)

    // Encrypted prefs for sensitive data (auth token only). Null while the
    // phone's key store does not work: then nobody is signed in for the moment,
    // what is stored stays, and the next read tries again.
    @Volatile private var securePrefs: SharedPreferences? = null

    init {
        openSecurePrefs(OPEN_ATTEMPTS)
    }

    private val _isAuthenticated = MutableStateFlow(
        securePrefs?.getString(KEY_TOKEN, null) != null && getServerUrlSync() != null
    )
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated

    // Triggered when server returns 401 Unauthorized
    private val _authError = MutableStateFlow(false)
    val authError: StateFlow<Boolean> = _authError

    fun triggerAuthError() {
        Log.d("AuthRepository", "Auth error triggered - token expired or invalid")
        _authError.value = true
    }

    fun clearAuthError() {
        _authError.value = false
    }

    /**
     * The only place that sets [securePrefs]. Readers take it without waiting
     * for the lock, so it is ready before they can see it.
     */
    @Synchronized
    private fun openSecurePrefs(attempts: Int, startOver: Boolean = false): SharedPreferences? {
        securePrefs?.let { return it }
        val opened = openEncryptedPrefs(attempts) ?: if (startOver) recreateEncryptedPrefs() else return null
        prepare(opened)
        securePrefs = opened
        return opened
    }

    private fun readableSecurePrefs(): SharedPreferences? =
        securePrefs ?: reopenSecurePrefs()

    /** Tells in the lock what it found, so it cannot undo what a sign-in or sign-out says. */
    @Synchronized
    private fun reopenSecurePrefs(): SharedPreferences? =
        securePrefs ?: openSecurePrefs(attempts = 1)?.also { signInChanged() }

    /** For a new sign-in: only that may replace a stored one that cannot be read. */
    private fun writableSecurePrefs(): SharedPreferences = checkNotNull(openSecurePrefs(OPEN_ATTEMPTS, startOver = true))

    /** Before anything in it is used. */
    private fun prepare(securePrefs: SharedPreferences) {
        // Ended while it could not be read
        if (plainPrefs.getBoolean(KEY_SIGN_IN_ENDED, false) && securePrefs.edit().removeSignIn().commit()) {
            plainPrefs.edit().remove(KEY_SIGN_IN_ENDED).apply()
        }
        migrateToPlainPrefs(securePrefs)
    }

    private fun SharedPreferences.Editor.removeSignIn() = remove(KEY_TOKEN).remove(KEY_REFRESH_TOKEN)

    // Listeners told when the signed-in account (server + user) changes:
    // login, logout, or a different user signing in. Token refreshes for the
    // same user don't fire.
    private val accountListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var lastAccountKey: String? = null

    fun addAccountChangeListener(listener: () -> Unit) {
        accountListeners.add(listener)
    }

    private fun notifyIfAccountChanged() {
        val key = getAccountKeySync()
        if (key == lastAccountKey) return
        lastAccountKey = key
        accountListeners.forEach { listener ->
            try {
                listener()
            } catch (e: Exception) {
                Log.w("AuthRepository", "Account listener failed", e)
            }
        }
    }

    fun getTokenSync(): String? {
        return readableSecurePrefs()?.getString(KEY_TOKEN, null)
    }

    fun getRefreshTokenSync(): String? {
        return readableSecurePrefs()?.getString(KEY_REFRESH_TOKEN, null)
    }

    /** A new sign-in: nothing of the one before stays, also when there is no refresh token. */
    @Synchronized
    fun saveTokens(accessToken: String, refreshToken: String?) {
        val editor = writableSecurePrefs().edit().putString(KEY_TOKEN, accessToken)
        if (refreshToken != null) editor.putString(KEY_REFRESH_TOKEN, refreshToken) else editor.remove(KEY_REFRESH_TOKEN)
        editor.apply()
        plainPrefs.edit().remove(KEY_SIGN_IN_ENDED).apply()
        signInChanged()
    }

    private fun signInChanged() {
        _isAuthenticated.value = getTokenSync() != null && getServerUrlSync() != null
        notifyIfAccountChanged()
    }

    @Synchronized
    fun clearToken() {
        val stored = readableSecurePrefs()
        if (stored != null) {
            stored.edit().removeSignIn().apply()
        } else {
            plainPrefs.edit().putBoolean(KEY_SIGN_IN_ENDED, true).apply()
        }
        _isAuthenticated.value = false
        notifyIfAccountChanged()
    }

    /** A sign-in belongs to its server: another address ends it, also one that cannot be read now. */
    @Synchronized
    fun saveServerUrl(url: String) {
        val editor = plainPrefs.edit().putString(KEY_SERVER_URL, url.trim().trimEnd('/'))
        val stored = readableSecurePrefs()
        if (AccountKey.normaliseServer(url) != AccountKey.normaliseServer(getServerUrlSync())) {
            if (stored != null) stored.edit().removeSignIn().apply() else editor.putBoolean(KEY_SIGN_IN_ENDED, true)
        }
        editor.apply()
        signInChanged()
    }

    fun getServerUrlSync(): String? {
        return plainPrefs.getString(KEY_SERVER_URL, null)?.trim()?.trimEnd('/')
    }

    fun hasServerUrl(): Boolean {
        return getServerUrlSync() != null
    }

    /**
     * The current account ("server#userId"), or null when logged out. Used to
     * scope the offline progress queue and downloads to one account.
     */
    fun getAccountKeySync(): String? = AccountKey.of(getServerUrlSync(), getTokenSync())

    /** Server, access token and account that belong together, or null when signed out. */
    fun currentSession(): Session? {
        while (true) {
            val server = getServerUrlSync() ?: return null
            val token = getTokenSync() ?: return null
            // Somebody signed in while these were read: read them again.
            if (server != getServerUrlSync() || token != getTokenSync()) continue
            return Session(server, token, AccountKey.of(server, token))
        }
    }

    /**
     * New tokens after a refresh with [usedRefreshToken], which stays when the
     * server sent no other one. False, and nothing
     * is saved, when that one is not in use any more: signed out meanwhile, or
     * signed in as somebody else.
     */
    @Synchronized
    fun rotateTokens(usedRefreshToken: String, accessToken: String, refreshToken: String?): Boolean {
        if (getRefreshTokenSync() != usedRefreshToken) return false
        saveTokens(accessToken, refreshToken ?: usedRefreshToken)
        return true
    }

    /** [clearToken] after the server refused [usedRefreshToken], when that one is still in use. */
    @Synchronized
    fun clearRefusedToken(usedRefreshToken: String) {
        if (getRefreshTokenSync() == usedRefreshToken) clearToken()
    }

    // Cache user info for offline display
    fun saveUserInfo(username: String, displayName: String?, avatar: String?) {
        plainPrefs.edit()
            .putString(KEY_USERNAME, username)
            .putString(KEY_DISPLAY_NAME, displayName)
            .putString(KEY_AVATAR, avatar)
            .apply()
    }

    fun getCachedUsername(): String? {
        return plainPrefs.getString(KEY_USERNAME, null)
    }

    fun getCachedDisplayName(): String? {
        return plainPrefs.getString(KEY_DISPLAY_NAME, null)
    }

    fun getCachedAvatar(): String? {
        return plainPrefs.getString(KEY_AVATAR, null)
    }

    /**
     * Get the local file path for the cached avatar image
     */
    fun getCachedAvatarFile(): File {
        return File(context.filesDir, "cached_avatar.jpg")
    }

    /**
     * Check if we have a locally cached avatar image
     */
    fun hasCachedAvatarImage(): Boolean {
        return getCachedAvatarFile().exists()
    }

    /**
     * Delete the cached avatar image file
     */
    fun clearCachedAvatarImage() {
        try {
            getCachedAvatarFile().delete()
        } catch (e: Exception) {
            Log.e("AuthRepository", "Failed to delete cached avatar", e)
        }
    }

    fun clearUserInfo() {
        plainPrefs.edit()
            .remove(KEY_USERNAME)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_AVATAR)
            .apply()
        clearCachedAvatarImage()
    }

    // Playback speed preference (global setting)
    fun savePlaybackSpeed(speed: Float) {
        plainPrefs.edit().putFloat(KEY_PLAYBACK_SPEED, speed).putBoolean(KEY_PLAYBACK_SPEED_CHOSEN, true).apply()
    }

    /** Null when none was chosen in the player. */
    fun getPlaybackSpeed(): Float? {
        val speed = plainPrefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f)
        // Earlier versions stored 1.0 without anybody choosing it
        return speed.takeIf { it != 1.0f || plainPrefs.getBoolean(KEY_PLAYBACK_SPEED_CHOSEN, false) }
    }

    /**
     * Migrate non-sensitive data from encrypted prefs to plain prefs.
     * Runs once — if plain prefs already have a server URL, skip.
     */
    private fun migrateToPlainPrefs(securePrefs: SharedPreferences) {
        if (plainPrefs.getString(KEY_SERVER_URL, null) != null) return
        try {
            val serverUrl = securePrefs.getString(KEY_SERVER_URL, null)
            val username = securePrefs.getString(KEY_USERNAME, null)
            val displayName = securePrefs.getString(KEY_DISPLAY_NAME, null)
            val avatar = securePrefs.getString(KEY_AVATAR, null)
            val speed = securePrefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f)

            if (serverUrl != null) {
                plainPrefs.edit()
                    .putString(KEY_SERVER_URL, serverUrl)
                    .putString(KEY_USERNAME, username)
                    .putString(KEY_DISPLAY_NAME, displayName)
                    .putString(KEY_AVATAR, avatar)
                    .putFloat(KEY_PLAYBACK_SPEED, speed)
                    .apply()
                // Clean up old keys from encrypted prefs
                securePrefs.edit()
                    .remove(KEY_SERVER_URL)
                    .remove(KEY_USERNAME)
                    .remove(KEY_DISPLAY_NAME)
                    .remove(KEY_AVATAR)
                    .remove(KEY_PLAYBACK_SPEED)
                    .apply()
                Log.d("AuthRepository", "Migrated non-sensitive data to plain prefs")
            }
        } catch (e: Exception) {
            Log.e("AuthRepository", "Migration failed (encrypted prefs may already be corrupted)", e)
        }
    }

    /**
     * Null when it cannot be opened. The Android Keystore is known to throw for
     * a while, e.g. right after the phone is unlocked or an OS update, and a
     * check in the background can meet that too. So a failure deletes nothing.
     * Tries again at once, without a pause: this runs on the main thread.
     */
    private fun openEncryptedPrefs(attempts: Int): SharedPreferences? {
        repeat(attempts) { attempt ->
            try {
                return createEncryptedPrefs()
            } catch (e: Exception) {
                Log.w("AuthRepository", "EncryptedSharedPreferences creation failed (attempt ${attempt + 1}/$attempts)", e)
            }
        }
        return null
    }

    private fun createEncryptedPrefs(): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private fun recreateEncryptedPrefs(): SharedPreferences {
        Log.e("AuthRepository", "Encrypted preferences cannot be opened; starting over for the new sign-in")
        clearCorruptedData()
        return createEncryptedPrefs()
    }

    private fun clearCorruptedData() {
        // Not only the file: the loaded preferences would stay, with the old keys
        if (!context.deleteSharedPreferences(PREFS_NAME)) {
            Log.e("AuthRepository", "Failed to delete corrupted prefs")
        }

        // Clear the master key from Android Keystore
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            Log.d("AuthRepository", "Deleted corrupted master key from Keystore")
        } catch (e: Exception) {
            Log.e("AuthRepository", "Failed to delete master key from Keystore", e)
        }

        // Also clear the Tink keyset preferences
        try {
            val tinkPrefsFile = File(context.filesDir.parent, "shared_prefs/__androidx_security_crypto_encrypted_prefs__.xml")
            if (tinkPrefsFile.exists()) {
                tinkPrefsFile.delete()
                Log.d("AuthRepository", "Deleted Tink keyset file")
            }
        } catch (e: Exception) {
            Log.e("AuthRepository", "Failed to delete Tink keyset file", e)
        }
    }

    companion object {
        private const val PREFS_NAME = "secure_prefs"
        private const val OPEN_ATTEMPTS = 3
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_SIGN_IN_ENDED = "sign_in_ended"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_USERNAME = "cached_username"
        private const val KEY_DISPLAY_NAME = "cached_display_name"
        private const val KEY_AVATAR = "cached_avatar"
        private const val KEY_PLAYBACK_SPEED = "playback_speed"
        private const val KEY_PLAYBACK_SPEED_CHOSEN = "playback_speed_chosen"
    }
}
