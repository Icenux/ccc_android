package io.github.icenux.ccc.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import io.github.icenux.ccc.data.CccApi
import io.github.icenux.ccc.data.Pairing
import io.github.icenux.ccc.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Allow / Deny tapped in an approval's notification: answered without opening the app. */
class ApprovalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val decision = intent.getStringExtra(EXTRA_DECISION) ?: return
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        val settings = Settings(context)
        if (id < 0 || !settings.configured) return
        // The number of an approval means something only at the ccc that asked: a notification left from another
        // one (the app has switched since, #80) would decide whatever has that number here. It answers nothing
        // and goes; if this ccc does wait for the same number, the next check shows it again.
        val server = settings.server
        if (intent.getStringExtra(EXTRA_SERVER) != (Pairing.origin(server) ?: server.trim())) {
            NotificationManagerCompat.from(context).cancel(key, WatchService.ALERT_ID)
            settings.shownAlerts = settings.shownAlerts - key
            return
        }
        // Allowing runs a command on the computer: never from a locked phone (Deny is always safe).
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        if (decision == "allow" && keyguard?.isDeviceLocked == true) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // A receiver has some ten seconds: past them the system takes the app for hung.
                withTimeout(ANSWER_TIMEOUT_MS) { CccApi(server, settings.token).decide(id, decision) }
                NotificationManagerCompat.from(context).cancel(key, WatchService.ALERT_ID)
            } catch (e: Exception) {
                // Not answered (offline, too slow, already decided, an address that can't be read): the notification
                // stays to open the app. Nothing may escape from here: it would take the whole app down.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_DECISION = "decision"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_SERVER = "server"
        private const val ANSWER_TIMEOUT_MS = 8_000L

        /** [origin]: the ccc the approval is of (Pairing.origin); the answer goes nowhere else. */
        fun intent(context: Context, permissionId: Int, decision: String, key: String, origin: String): PendingIntent {
            val intent = Intent(context, ApprovalReceiver::class.java)
                .putExtra(EXTRA_ID, permissionId)
                .putExtra(EXTRA_DECISION, decision)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_SERVER, origin)
            val code = permissionId * 2 + if (decision == "allow") 0 else 1
            return PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}

/** The lasting notification swiped out of the shade: shown again at once (its switch in Settings is the way to remove it). */
class WatchDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WatchService.restoreWatching(context)
    }

    companion object {
        fun intent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(context, 0, Intent(context, WatchDismissedReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/** After the phone starts (or the app is updated): watch again if notifications are on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            WatchService.sync(context)
        }
    }
}
