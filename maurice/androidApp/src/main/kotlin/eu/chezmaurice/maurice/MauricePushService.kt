package eu.chezmaurice.maurice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import eu.chezmaurice.core.push.PushNotice
import eu.chezmaurice.core.push.PushTap
import eu.chezmaurice.maurice.sections.AppSections
import eu.chezmaurice.maurice.platform.PushPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * UnifiedPush's side of the app: the distributor (ntfy) hands it an endpoint
 * and Web Push keys, which go to the households; then messages, decrypted by
 * the connector, become notifications. No Google anywhere.
 */
class MauricePushService : PushService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session get() = (application as MauriceApplication).session

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: run { Log.w(TAG, "endpoint without Web Push keys: not used"); return }
        PushPrefs.save(this, endpoint.url, keys.pubKey, keys.auth)
        scope.launch { session.registerPush(endpoint.url, keys.pubKey, keys.auth) }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) { Log.w(TAG, "message not decrypted: dropped"); return }
        val notice = PushNotice.parse(message.content.decodeToString()) ?: return
        notify(notice)
        // An entry shared with the member while the app is open: its list reads itself again.
        if (notice.tap is PushTap.Entry) AppSections.entriesChanged()
    }

    override fun onUnregistered(instance: String) {
        val old = PushPrefs.load(this)?.first
        PushPrefs.clear(this)
        if (old != null) scope.launch { session.unregisterPush(old) }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.w(TAG, "registration failed: $reason")
    }

    /**
     * A tap opens the conversation, or — Carnet being a section of the app
     * since 7 December 2026 — the entry another member shared.
     */
    private fun notify(notice: PushNotice) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notifications_channel), NotificationManager.IMPORTANCE_HIGH))
        val title = notice.title ?: "Maurice"
        val tap = notice.tap
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            when (tap) {
                is PushTap.Conversation -> putExtra(EXTRA_CONVERSATION, tap.id)
                is PushTap.Entry -> putExtra(EXTRA_ENTRY, tap.ref)
                null -> {}
            }
            putExtra(EXTRA_HOUSEHOLD, notice.householdTag)
        }
        // One notification per conversation or entry: a second push about it replaces the first.
        val key = when (tap) {
            is PushTap.Conversation -> tap.id
            is PushTap.Entry -> "e:" + tap.ref
            null -> title
        }.hashCode()
        val pending = PendingIntent.getActivity(this, if (tap is PushTap.Conversation) tap.id.hashCode() else key, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(notice.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(key, notification) }
    }

    companion object {
        private const val TAG = "maurice.push"
        private const val CHANNEL = "messages"
        const val EXTRA_CONVERSATION = "eu.chezmaurice.maurice.conversation"
        const val EXTRA_ENTRY = "eu.chezmaurice.maurice.entry"
        const val EXTRA_HOUSEHOLD = "eu.chezmaurice.maurice.household"
    }
}
