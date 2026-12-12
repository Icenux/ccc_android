package io.github.icenux.ccc.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import io.github.icenux.ccc.MainActivity
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Alert
import io.github.icenux.ccc.data.AlertKind
import io.github.icenux.ccc.data.AlertChanges
import io.github.icenux.ccc.data.Alerts
import io.github.icenux.ccc.data.ApiException
import io.github.icenux.ccc.data.CccApi
import io.github.icenux.ccc.data.LateLook
import io.github.icenux.ccc.data.Change
import io.github.icenux.ccc.data.LimitUsage
import io.github.icenux.ccc.data.Pairing
import io.github.icenux.ccc.data.QuestionWatch
import io.github.icenux.ccc.data.ServerEvent
import io.github.icenux.ccc.data.Settings
import io.github.icenux.ccc.data.Status
import io.github.icenux.ccc.data.Usage
import io.github.icenux.ccc.data.Waiting
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

/**
 * Keeps ccc's event stream open while the app is closed and turns what
 * needs you into notifications: an approval (with Allow / Deny right in
 * it), a question Claude Code asks in its terminal, an error, a usage
 * limit, a finished reply. A foreground service — the only way Android
 * lets an app keep a connection; there's no push server, everything stays
 * on the tailnet.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checking = Mutex()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channels(this)
        val watching = watching(this, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(WATCH_ID, watching, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(WATCH_ID, watching)
        }
        // Without it the phone sleeps with the screen off and the connection (and every check) stalls until it wakes (#55).
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ccc:watch")?.apply { setReferenceCounted(false); acquire() }
        scope.launch { watch() }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(io.github.icenux.ccc.data.Language.wrap(newBase))

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started again when a setting changed (the lasting notification on / off): show it at once.
        scope.launch { refreshWatching() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private suspend fun watch() {
        val settings = Settings(this)
        if (!settings.configured || !settings.notifications) {
            stopSelf()
            return
        }
        val server = settings.server
        val origin = Pairing.origin(server) ?: server.trim()
        // What is in the shade and in shownAlerts came from another ccc (#80): none of it belongs to this one.
        if (settings.alertsServer != origin) {
            forgetAlerts(this)
            settings.alertsServer = origin
        }
        // A saved address this build no longer takes (plain http outside a private network): nothing to watch.
        val api = try {
            CccApi(server, settings.token)
        } catch (e: IllegalArgumentException) {
            stopSelf()
            return
        }
        val questions = QuestionWatch({ api.conversations() }, { api.terminal(it).screen })
        // The stream only tells about changes; an exhausted usage window or a lost event is caught by looking now and then.
        scope.launch {
            while (true) {
                delay(RECHECK_MS)
                try {
                    check(api, settings, origin, questions, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "periodic check failed", e)
                }
            }
        }
        // A dialog Claude Code draws a moment after the event that told of it: its terminal is read once more when
        // the conversation has gone quiet, not only by the look made every minute.
        val late = LateLook(scope, { delay(LATE_LOOK_MS) }) { id ->
            try {
                check(api, settings, origin, questions, Change(conversations = listOf(id)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "late look failed", e)
            }
        }
        var wait = 2_000L
        while (true) {
            try {
                api.events().collect { event ->
                    wait = 2_000L
                    val change = (event as? ServerEvent.Changed)?.change
                    // Just connected (no change): anything may have happened meanwhile, so every terminal is looked at.
                    check(api, settings, origin, questions, change)
                    if (change != null) {
                        late.forget(change.removed)
                        // Only where there is a terminal to read (and none at all with the questions switched off).
                        late.after(change.conversations.filter(questions::hasTerminal))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only ccc's own refusal means this phone was signed out; a 401 of a proxy or a captive portal
                // in its place must not switch the notifications off for good (#37).
                if (e is ApiException && e.code == 401 && e.fromCcc) {
                    settings.notifications = false
                    stopSelf()
                    return
                }
                // Anything else (a dropped connection, an answer that can't be read) is not the end of watching.
                Log.w(TAG, "watching interrupted, reconnecting", e)
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(30_000L)
        }
    }

    /** What one look at ccc brought; the lasting notification shows the same, so it doesn't ask again. */
    private class Looked(val usage: Usage?, val status: Status, val waiting: List<Waiting>)

    /**
     * [origin]: the ccc that [api] talks to, which the notifications' buttons carry (see ApprovalReceiver).
     * [change]: what the event told, null for a look at everything (see [QuestionWatch.look]).
     */
    private suspend fun check(api: CccApi, settings: Settings, origin: String, questions: QuestionWatch, change: Change?) =
        checking.withLock {
            val kinds = settings.alertKinds
            // Usage is a nicety here: if it can't be read, the other alerts still go out.
            val usage = try { api.usage() } catch (e: ApiException) { null }
            // Questions go with the approvals: switched off, no terminal is read at all.
            var asked = if (AlertKind.APPROVAL in kinds) questions.look(change) else emptyList<Alert.Question>().also { questions.forget() }
            suspend fun look(): Pair<Looked, AlertChanges> {
                val permissions = api.permissions()
                val looked = Looked(usage, api.status(), api.waiting())
                return looked to Alerts.changes(permissions, looked.waiting, settings.shownAlerts, looked.status.pendingUpdate,
                    kinds, usage, asked)
            }
            var (looked, changes) = look()
            if (changes.show.isNotEmpty()) {
                // A conversation open in the computer's TUI is marked seen within moments: look again before notifying,
                // so what you are looking at never reaches the phone (not even for a flash). The same for a question
                // answered at the computer right away: its terminal is read once more.
                delay(SETTLE_MS)
                val fresh = changes.show.filterIsInstance<Alert.Question>().map { it.conversationId }
                if (fresh.isNotEmpty()) asked = questions.look(Change(conversations = fresh))
                look().let { looked = it.first; changes = it.second }
            }
            val manager = NotificationManagerCompat.from(this)
            changes.gone.forEach { manager.cancel(it, ALERT_ID) }
            changes.show.forEach { post(this, it, origin) }
            settings.shownAlerts = settings.shownAlerts - changes.gone + changes.show.map { it.key }
            refreshWatching(api, looked)
        }

    /**
     * The always-there notification: plain, or (as chosen) with the usage and the conversation counts —
     * those of [looked] when a check has just read them, otherwise asked for here.
     */
    private suspend fun refreshWatching(api: CccApi? = null, looked: Looked? = null) {
        val settings = Settings(this)
        val stats = if (settings.persistent && settings.configured) {
            try {
                val client = api ?: CccApi(settings.server, settings.token)
                val usage = if (looked != null) looked.usage else try { client.usage() } catch (e: ApiException) { null }
                val status = looked?.status ?: client.status()
                val needYou = (looked?.waiting ?: client.waiting()).size
                val limit = listOfNotNull(
                    // The limits that apply now: a plan without a 5-hour window shows none (ccc still sends the windows).
                    usage?.applying(LimitUsage.SESSION)?.let { getString(R.string.persistent_limit_5h, it.percent.roundToInt()) },
                    usage?.applying(LimitUsage.WEEKLY)?.let { getString(R.string.persistent_limit_7d, it.percent.roundToInt()) },
                ).joinToString(" · ").ifEmpty { getString(R.string.persistent_limit_unknown) }
                getString(R.string.persistent_counts, status.conversations, needYou) to limit
            } catch (e: IOException) {
                return
            } catch (e: IllegalArgumentException) {
                return  // the saved address is none CccApi takes
            }
        } else {
            null
        }
        lastStats = stats
        try {
            NotificationManagerCompat.from(this).notify(WATCH_ID, watching(this, stats))
        } catch (e: SecurityException) {
            // Notifications aren't allowed (Android 13+): nothing to show.
        }
    }

    companion object {
        const val CHANNEL_WATCH = "watch"
        // A channel's sound can't change once it exists: ccc's own sound came with new ids (ccc_TUI#268);
        // the old ones are removed in [channels].
        const val CHANNEL_APPROVALS = "approvals_ccc_sound"
        const val CHANNEL_NEEDS_YOU = "needs_you_ccc_sound"
        private val OLD_CHANNELS = listOf("approvals", "needs_you")
        const val SETTLE_MS = 4_000L
        const val RECHECK_MS = 60_000L
        /** How long a conversation is quiet before its terminal is read once more (see [LateLook]). */
        const val LATE_LOOK_MS = 5_000L
        private const val TAG = "WatchService"
        const val WATCH_ID = 1
        const val ALERT_ID = 2
        const val EXTRA_CONVERSATION = "conversation"

        /** What the lasting notification showed last: put back as it was when it is swiped away. */
        @Volatile
        private var lastStats: Pair<String, String>? = null

        /**
         * The lasting notification was swiped away (Android 14+ lets you swipe even an ongoing one):
         * back it comes. Only its switch in Settings takes it away.
         */
        fun restoreWatching(context: Context) {
            val settings = Settings(context)
            if (!settings.configured || !settings.notifications || !settings.persistent) return
            try {
                NotificationManagerCompat.from(context).notify(WATCH_ID, watching(context, lastStats))
            } catch (e: SecurityException) {
                // Notifications aren't allowed (Android 13+): nothing to show.
            }
        }

        /** Another ccc is in use (#80): the watching of the one before stops, and starts again for this one. */
        fun restart(context: Context) {
            context.stopService(Intent(context, WatchService::class.java))
            forgetAlerts(context)
            sync(context)
        }

        /** The conversation is open in the app: its "finished" alert is read, out of the shade (#130). */
        fun seen(context: Context, conversationId: Int) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val tag = "w:$conversationId:${AlertKind.DONE}"
            manager.activeNotifications?.filter { it.id == ALERT_ID && it.tag == tag }?.forEach { manager.cancel(it.tag, it.id) }
        }

        /**
         * Takes every alert out of the shade and forgets which were shown: they are of the ccc used before. One
         * left there offered Allow for a command of that ccc while the app already talked to another one.
         */
        fun forgetAlerts(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.activeNotifications?.filter { it.id == ALERT_ID }?.forEach { manager.cancel(it.tag, it.id) }
            Settings(context).shownAlerts = emptySet()
        }

        /** Start or stop watching, as the setting says. */
        fun sync(context: Context) {
            val settings = Settings(context)
            val intent = Intent(context, WatchService::class.java)
            if (settings.configured && settings.notifications) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.stopService(intent)
            }
        }

        /** The lasting "watching" notification; [stats] = (counts, limit) for the lasting one with numbers. */
        fun watching(context: Context, stats: Pair<String, String>?): Notification {
            val builder = NotificationCompat.Builder(context, CHANNEL_WATCH)
                .setSmallIcon(R.drawable.ic_notification)
                .setLargeIcon(largeIcon(context))
                .setContentIntent(openApp(context, null))
                .setDeleteIntent(WatchDismissedReceiver.intent(context))
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_MIN)
            if (stats == null) {
                builder.setContentTitle(context.getString(R.string.watch_title))
                    .setContentText(context.getString(R.string.watch_text))
            } else {
                builder.setContentTitle(stats.second).setContentText(stats.first)
            }
            return builder.build()
        }

        /** The app's launcher icon as the notification's large icon (the small one is only a white glyph). */
        fun largeIcon(context: Context): android.graphics.Bitmap? =
            ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.let { icon ->
                val size = context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
                androidx.core.graphics.drawable.DrawableCompat.wrap(icon).toBitmap(size, size)
            }

        fun channels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            OLD_CHANNELS.forEach(manager::deleteNotificationChannel)
            manager.createNotificationChannels(listOf(
                NotificationChannel(CHANNEL_APPROVALS, context.getString(R.string.channel_approvals), NotificationManager.IMPORTANCE_HIGH)
                    .withCccSound(context),
                NotificationChannel(CHANNEL_NEEDS_YOU, context.getString(R.string.channel_needs_you), NotificationManager.IMPORTANCE_DEFAULT)
                    .withCccSound(context),
                NotificationChannel(CHANNEL_WATCH, context.getString(R.string.channel_watch), NotificationManager.IMPORTANCE_MIN),
            ))
        }

        /** ccc's own sound (res/raw/ccc_notify.ogg, the same as ccc on the computer); the system settings may change it. */
        fun soundUri(context: Context): Uri = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/${R.raw.ccc_notify}")

        private fun NotificationChannel.withCccSound(context: Context) = apply {
            setSound(soundUri(context), AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
        }

        /** The app, on a conversation when [conversationId] is given. */
        fun openApp(context: Context, conversationId: Int?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            conversationId?.let { intent.putExtra(EXTRA_CONVERSATION, it) }
            return PendingIntent.getActivity(context, conversationId ?: 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        /** What a locked screen shows of an approval or a question: only that one waits — not the command, not the text. */
        private fun hidden(context: Context): Notification = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.approval_waiting))
            .build()

        /** "The weekly limit is used up.", with the model in front when it is a limit of one model only. */
        internal fun usageLimitText(context: Context, alert: Alert.UsageLimit): String = listOfNotNull(
            alert.model,
            when (alert.window) {
                "5h" -> context.getString(R.string.usage_limit_5h)
                "7d" -> context.getString(R.string.usage_limit_7d)
                // A kind of limit the app has no words for: the title alone says a limit is reached.
                else -> null
            },
        ).joinToString(": ")

        /** Shows [alert]; [origin] is the ccc it came from. */
        internal fun post(context: Context, alert: Alert, origin: String) {
            val builder = when (alert) {
                is Alert.Approval -> {
                    val p = alert.permission
                    val builder = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
                        .setContentTitle(context.getString(R.string.approval_title, p.conversation ?: "Claude", p.tool))
                        .setContentText(p.input.values.firstOrNull()?.toString()?.trim('"')?.take(200).orEmpty())
                        .setContentIntent(openApp(context, p.conversationId))
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPublicVersion(hidden(context))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    // Allow / Deny live in the full notification only: on a locked screen the public version has no buttons.
                    // (setAuthenticationRequired(true) is left out: it makes the shade close after every tap.)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        listOf(R.string.allow to "allow", R.string.deny to "deny").forEach { (label, decision) ->
                            builder.addAction(
                                NotificationCompat.Action.Builder(0, context.getString(label),
                                    ApprovalReceiver.intent(context, p.id, decision, alert.key, origin))
                                    .build(),
                            )
                        }
                    }
                    builder
                }
                is Alert.Question -> NotificationCompat.Builder(context, CHANNEL_APPROVALS)
                    .setContentTitle(alert.name)
                    .setContentText(alert.prompt.question.ifBlank { alert.prompt.options.first().label }.take(200))
                    .setSubText(context.getString(R.string.prompt_title))
                    .setContentIntent(openApp(context, alert.conversationId))
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(hidden(context))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setAutoCancel(true)
                is Alert.Update -> NotificationCompat.Builder(context, CHANNEL_NEEDS_YOU)
                    .setContentTitle(context.getString(R.string.update_notification_title))
                    .setContentText(alert.version?.let { context.getString(R.string.update_available, it) } ?: context.getString(R.string.update_available_any))
                    .setContentIntent(openApp(context, null))
                    .setAutoCancel(true)
                is Alert.UsageLimit -> NotificationCompat.Builder(context, CHANNEL_NEEDS_YOU)
                    .setContentTitle(context.getString(R.string.usage_limit_title))
                    .setContentText(usageLimitText(context, alert))
                    .setContentIntent(openApp(context, null))
                    .setAutoCancel(true)
                is Alert.NeedsYou -> NotificationCompat.Builder(context, CHANNEL_NEEDS_YOU)
                    .setContentTitle(alert.waiting.name)
                    .setContentText(when (alert.waiting.kind) {
                        "done" -> context.getString(R.string.waiting_done)
                        "error" -> context.getString(R.string.waiting_error)
                        "limit" -> context.getString(R.string.waiting_limit)
                        else -> alert.waiting.label
                    })
                    .setContentIntent(openApp(context, alert.waiting.conversationId))
                    .setAutoCancel(true)
            }
            val notification: Notification = builder.setSmallIcon(R.drawable.ic_notification).setLargeIcon(largeIcon(context)).build()
            try {
                NotificationManagerCompat.from(context).notify(alert.key, ALERT_ID, notification)
            } catch (e: SecurityException) {
                // Notifications aren't allowed (Android 13+): nothing to show.
            }
        }
    }
}
