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
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    // Encrypted prefs for sensitive data (auth token only)
    private val securePrefs: SharedPreferences = createEncryptedPrefs()

    // Plain prefs for non-sensitive data that must survive app updates
    private val plainPrefs: SharedPreferences =
        context.getSharedPreferences("sappho_prefs", Context.MODE_PRIVATE)

    init {
        // One-time migration: move non-sensitive data from encrypted to plain prefs
        migrateToPlainPrefs()
    }

    private val _isAuthenticated = MutableStateFlow(getTokenSync() != null && getServerUrlSync() != null)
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

    fun saveToken(token: String) {
        securePrefs.edit().putString(KEY_TOKEN, token).apply()
        _isAuthenticated.value = getTokenSync() != null && getServerUrlSync() != null
        notifyIfAccountChanged()
    }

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
        return securePrefs.getString(KEY_TOKEN, null)
    }

    fun saveRefreshToken(token: String) {
        securePrefs.edit().putString(KEY_REFRESH_TOKEN, token).apply()
    }

    fun getRefreshTokenSync(): String? {
        return securePrefs.getString(KEY_REFRESH_TOKEN, null)
    }

    fun clearRefreshToken() {
        securePrefs.edit().remove(KEY_REFRESH_TOKEN).apply()
    }

    /**
     * Persist a freshly issued access token (and, when present, its rotated
     * refresh token). Reuses [saveToken] so isAuthenticated stays in sync.
     */
    @Synchronized
    fun saveTokens(accessToken: String, refreshToken: String?) {
        saveToken(accessToken)
        if (refreshToken != null) {
            saveRefreshToken(refreshToken)
        }
    }

    @Synchronized
    fun clearToken() {
        securePrefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .apply()
        _isAuthenticated.value = false
        notifyIfAccountChanged()
    }

    fun saveServerUrl(url: String) {
        plainPrefs.edit().putString(KEY_SERVER_URL, url.trim().trimEnd('/')).apply()
        _isAuthenticated.value = getTokenSync() != null && getServerUrlSync() != null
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
     * [saveTokens] after a refresh with [usedRefreshToken]. False, and nothing
     * is saved, when that one is not in use any more: signed out meanwhile, or
     * signed in as somebody else.
     */
    @Synchronized
    fun rotateTokens(usedRefreshToken: String, accessToken: String, refreshToken: String?): Boolean {
        if (getRefreshTokenSync() != usedRefreshToken) return false
        saveTokens(accessToken, refreshToken)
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
        plainPrefs.edit().putFloat(KEY_PLAYBACK_SPEED, speed).apply()
    }

    fun getPlaybackSpeed(): Float {
        return plainPrefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f)
    }

    /**
     * Migrate non-sensitive data from encrypted prefs to plain prefs.
     * Runs once — if plain prefs already have a server URL, skip.
     */
    private fun migrateToPlainPrefs() {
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

    private fun createEncryptedPrefs(): SharedPreferences {
        // Android Keystore is known to throw transient errors (e.g. right after
        // device unlock or an OS update). Retry before falling back to the
        // destructive wipe below — wiping on a transient failure permanently
        // destroys valid tokens and forces a re-login. Retries are immediate
        // (no sleep): this runs during Hilt singleton construction on the main
        // thread, so any delay here is startup jank, and transient Keystore
        // errors usually clear on the very next attempt.
        var lastError: Exception? = null
        repeat(CREATE_PREFS_MAX_ATTEMPTS) { attempt ->
            try {
                return EncryptedSharedPreferences.create(
                    context,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Exception) {
                lastError = e
                Log.w(
                    "AuthRepository",
                    "EncryptedSharedPreferences creation failed (attempt ${attempt + 1}/$CREATE_PREFS_MAX_ATTEMPTS)",
                    e
                )
            }
        }

        // Repeated failures — treat as true corruption and recreate from scratch.
        Log.e("AuthRepository", "Failed to open encrypted preferences after retries, clearing corrupted data", lastError)
        return run {
            clearCorruptedData()
            // Create new master key and prefs after clearing
            val newMasterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                newMasterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    private fun clearCorruptedData() {
        // Clear the SharedPreferences file
        try {
            val prefsFile = File(context.filesDir.parent, "shared_prefs/$PREFS_NAME.xml")
            if (prefsFile.exists()) {
                prefsFile.delete()
                Log.d("AuthRepository", "Deleted corrupted prefs file")
            }
        } catch (e: Exception) {
            Log.e("AuthRepository", "Failed to delete corrupted prefs file", e)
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
        private const val CREATE_PREFS_MAX_ATTEMPTS = 3
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_USERNAME = "cached_username"
        private const val KEY_DISPLAY_NAME = "cached_display_name"
        private const val KEY_AVATAR = "cached_avatar"
        private const val KEY_PLAYBACK_SPEED = "playback_speed"
    }
}
