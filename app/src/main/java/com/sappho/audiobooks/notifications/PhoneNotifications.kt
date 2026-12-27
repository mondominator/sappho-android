package com.sappho.audiobooks.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.sappho.audiobooks.R
import com.sappho.audiobooks.data.remote.NotificationItem
import com.sappho.audiobooks.data.remote.QuietAuth
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.presentation.MainActivity
import com.sappho.audiobooks.presentation.notifications.NotificationTarget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A tap on a notification of the phone. Without a [target] it opens the bell. */
data class NotificationTap(val itemId: Int?, val target: NotificationTarget?)

/**
 * "Notifications on this phone": while it is on, [NotificationCheckWorker] asks
 * the person's own server now and then what is new in the bell, and it shows
 * as a notification of the phone. Nothing else is involved: no push service.
 *
 * It is turned on for one account. What is kept is that account and the newest
 * notification it has seen; what is on the screen is asked from the system.
 */
@Singleton
class PhoneNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: SapphoApi,
    private val authRepository: AuthRepository
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    private val _enabled = MutableStateFlow(isOnFor(authRepository.getAccountKeySync()))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _tap = MutableStateFlow<NotificationTap?>(null)
    val tap: StateFlow<NotificationTap?> = _tap.asStateFlow()

    /** How often the account or the switch has changed. */
    @Volatile private var changes = 0

    init {
        authRepository.addAccountChangeListener(::accountChanged)
    }

    /**
     * Runs [act] in the lock with the account as it is then. The account is
     * read before: [AuthRepository] calls [accountChanged] while it holds its
     * own lock, so asking it from inside ours could make both wait for ever.
     */
    private inline fun <T> withAccount(act: (String?) -> T): T {
        while (true) {
            val before = changes
            val account = authRepository.getAccountKeySync()
            synchronized(this) {
                if (changes == before) return act(account)
            }
        }
    }

    /** False when the person switched them off for the app in the phone's settings. */
    fun isAllowed(): Boolean {
        createChannel()
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun turnOn(): Unit = withAccount { account ->
        if (account == null) return
        // No newest id yet: the first check only notes where to start.
        prefs.edit().clear().putString(KEY_ACCOUNT, account).apply()
        _enabled.value = true
        schedule()
    }

    /** Also at sign-out: nothing of the account is left on the phone. */
    @Synchronized
    fun turnOff() {
        changes++
        prefs.edit().clear().apply()
        _enabled.value = false
        stop()
    }

    /** The app was opened. Checks stop when the sign-in has expired, see [check]. */
    fun appOpened() = withAccount { if (isOnFor(it)) schedule() }

    /** Signed out, by the person ([turnOff] as well) or because the sign-in expired. */
    @Synchronized
    fun signedOut() {
        changes++
        _enabled.value = false
        stop()
    }

    /** [AuthRepository] calls it in its lock, so [account] is the latest. */
    private fun accountChanged() = accountChanged(authRepository.getAccountKeySync())

    @Synchronized
    private fun accountChanged(account: String?) {
        changes++
        when {
            account == null -> signedOut()
            isOnFor(account) -> {
                _enabled.value = true
                schedule()
            }
            prefs.contains(KEY_ACCOUNT) -> turnOff()
        }
    }

    /** One small request, and at most one notification. */
    suspend fun check() {
        // The whole check stays with the account it started with.
        val session = authRepository.currentSession() ?: return
        val account = session.account ?: return
        if (!isOnFor(account) || !isAllowed()) return

        val seenBefore = prefs.getInt(KEY_LAST_ID, 0)
        val response = api.checkNotifications(NotificationDigest.LIMIT, QuietAuth(session))
        if (authRepository.getAccountKeySync() != account) return
        if (response.code() == HTTP_UNAUTHORIZED) {
            // The person has to sign in again. The app says so when it is opened.
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            return
        }
        val items = response.body().takeIf { response.isSuccessful } ?: return
        withAccount { now ->
            // Signed out, or another account, while the server was answering.
            if (now != account || !isOnFor(account)) return
            val digest = if (prefs.contains(KEY_LAST_ID)) {
                NotificationDigest.of(items, prefs.getInt(KEY_LAST_ID, 0))
            } else {
                null
            }
            // All of them older than what was known before asking: the server was
            // restored from a backup, and counts on from there.
            val newest = items.maxOfOrNull { it.id } ?: 0
            if (newest < seenBefore && prefs.getInt(KEY_LAST_ID, 0) == seenBefore) {
                prefs.edit().putInt(KEY_LAST_ID, newest).apply()
            }
            noteSeen(items, NotificationDigest.LIMIT)
            digest?.let(::show)
        }
    }

    /**
     * The newest [limit] notifications of the bell are known. What has been
     * read leaves the screen, and none of these comes up (again).
     */
    fun bellSeen(items: List<NotificationItem>, limit: Int) = withAccount { if (isOnFor(it)) noteSeen(items, limit) }

    private fun noteSeen(items: List<NotificationItem>, limit: Int) {
        val newest = maxOf(items.maxOfOrNull { it.id } ?: 0, prefs.getInt(KEY_LAST_ID, 0))
        prefs.edit().putInt(KEY_LAST_ID, newest).apply()
        shown().forEach { (tag, ids) ->
            if (NotificationDigest.isDone(ids, items, limit)) manager.cancel(tag, NOTIFICATION_ID)
        }
    }

    /** Nothing in the bell is unread. */
    fun allRead() = shown().keys.forEach { manager.cancel(it, NOTIFICATION_ID) }

    /** One notification of the bell was read, in the app or by a tap. */
    fun read(id: Int) = shown().forEach { (tag, ids) ->
        if (ids == listOf(id)) manager.cancel(tag, NOTIFICATION_ID)
    }

    fun opened(intent: Intent) {
        // Reopened from the recent apps: that is not a new tap.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action != ACTION_OPEN) return
        // Other apps can start the main screen too, but only our own
        // notifications know this.
        val key = prefs.getString(KEY_TAP, null)
        if (key == null || intent.getStringExtra(EXTRA_KEY) != key) return
        val id = intent.getIntExtra(EXTRA_ID, 0).takeIf { it > 0 }
        val target = NotificationTarget.of(
            intent.getStringExtra(EXTRA_TYPE).orEmpty(),
            intent.getStringExtra(EXTRA_METADATA)
        )
        _tap.value = NotificationTap(id, target)
    }

    fun tapHandled() {
        _tap.value = null
    }

    private fun isOnFor(account: String?) = account != null && prefs.getString(KEY_ACCOUNT, null) == account

    private fun stop() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        allRead()
        _tap.value = null
    }

    private fun schedule() {
        val request = PeriodicWorkRequestBuilder<NotificationCheckWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Tag of each of our notifications on the screen, and what it stands for. */
    private fun shown(): Map<String, List<Int>> = manager.activeNotifications
        .filter { it.id == NOTIFICATION_ID }
        .associate { it.tag to it.notification.extras.getIntArray(EXTRA_IDS)?.toList().orEmpty() }

    private fun tapKey(): String = prefs.getString(KEY_TAP, null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_TAP, it).apply() }

    private fun show(digest: NotificationDigest) {
        val newest = digest.ids.first()
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN
            // Closes a player that is open above the main screen.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_KEY, tapKey())
            digest.single?.let {
                putExtra(EXTRA_ID, it.id)
                putExtra(EXTRA_TYPE, it.type)
                putExtra(EXTRA_METADATA, it.metadata)
            }
        }
        val style = if (digest.single != null) {
            NotificationCompat.BigTextStyle().bigText(digest.lines.first())
        } else {
            NotificationCompat.InboxStyle().also { digest.lines.forEach(it::addLine) }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(digest.title)
            .setContentText(digest.lines.first())
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, newest, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .addExtras(android.os.Bundle().apply { putIntArray(EXTRA_IDS, digest.ids.toIntArray()) })
            .build()
        try {
            manager.notify(newest.toString(), NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to show notifications")
        }
    }

    private fun createChannel() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "News from your server", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "What is new in the bell: books, collections and the wishlist" }
        )
    }

    companion object {
        private const val TAG = "PhoneNotifications"
        const val PREFS_NAME = "phone_notifications"
        const val CHANNEL_ID = "bell"
        const val WORK_NAME = "notification_check"
        const val ACTION_OPEN = "com.sappho.audiobooks.OPEN_NOTIFICATION"
        const val EXTRA_ID = "notification_id"
        const val EXTRA_TYPE = "notification_type"
        const val EXTRA_METADATA = "notification_metadata"
        private const val EXTRA_KEY = "notification_key"
        private const val EXTRA_IDS = "notification_ids"
        private const val NOTIFICATION_ID = 4100
        private const val KEY_ACCOUNT = "account"
        private const val KEY_LAST_ID = "last_id"
        private const val KEY_TAP = "tap"
        private const val HTTP_UNAUTHORIZED = 401

        /** The shortest Android allows; it may take longer to save battery. */
        private const val INTERVAL_MINUTES = 15L
    }
}
