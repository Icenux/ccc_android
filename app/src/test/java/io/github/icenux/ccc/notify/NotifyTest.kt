package io.github.icenux.ccc.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Alert
import io.github.icenux.ccc.data.Pairing
import io.github.icenux.ccc.data.PromptOption
import io.github.icenux.ccc.data.Settings
import io.github.icenux.ccc.data.TerminalPrompt
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** What the notifications' buttons and the installer do when things are not as they were. */
@RunWith(AndroidJUnit4::class)
class NotifyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private lateinit var server: HttpServer
    private val asked = CopyOnWriteArrayList<String>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            asked += exchange.requestURI.toString()
            exchange.sendResponseHeaders(200, 2)
            exchange.responseBody.use { it.write("{}".toByteArray()) }
        }
        server.start()
        WatchService.channels(context)
        ApkInstaller.problem.value = null
    }

    @After
    fun stop() = server.stop(0)

    private fun alert(key: String) = manager.notify(key, WatchService.ALERT_ID,
        NotificationCompat.Builder(context, WatchService.CHANNEL_APPROVALS).setSmallIcon(R.drawable.ic_notification).build())

    private fun alerts() = manager.activeNotifications.filter { it.id == WatchService.ALERT_ID }.map { it.tag }.toSet()

    @Test
    fun `allow in a notification of another ccc answers nothing and the notification goes`() {
        val settings = Settings(context)
        settings.save("http://127.0.0.1:${server.address.port}", "secret")
        settings.shownAlerts = setOf("p:5", "p:6")
        alert("p:5")
        val tapped = shadowOf(ApprovalReceiver.intent(context, 5, "allow", "p:5", "https://git.example.ts.net:443")).savedIntent

        ApprovalReceiver().onReceive(context, tapped)

        assertTrue(asked.isEmpty())
        assertEquals(emptySet<String>(), alerts())
        // Not "shown" any more: should this ccc wait for the same number, its own notification comes.
        assertEquals(setOf("p:6"), settings.shownAlerts)
    }

    @Test
    fun `a notification from before the app knew whose it is answers nothing either`() {
        val settings = Settings(context)
        settings.save("http://127.0.0.1:${server.address.port}", "secret")
        val origin = Pairing.origin(settings.server)!!
        val tapped = shadowOf(ApprovalReceiver.intent(context, 5, "deny", "p:5", origin)).savedIntent.apply { removeExtra("server") }

        ApprovalReceiver().onReceive(context, tapped)

        assertTrue(asked.isEmpty())
    }

    @Test
    fun `switching to another ccc takes the alerts of the one before away, the lasting notification stays`() {
        val settings = Settings(context)
        settings.shownAlerts = setOf("p:5", "w:3:error")
        alert("p:5")
        alert("w:3:error")
        manager.notify(WatchService.WATCH_ID, WatchService.watching(context, null))

        WatchService.forgetAlerts(context)

        assertEquals(emptySet<String>(), alerts())
        assertEquals(emptySet<String>(), settings.shownAlerts)
        assertEquals(listOf(WatchService.WATCH_ID), manager.activeNotifications.map { it.id })
    }

    @Test
    fun `approvals and what needs you ring with ccc's own sound and the old channels without it are gone`() {
        manager.createNotificationChannel(android.app.NotificationChannel("approvals", "old", NotificationManager.IMPORTANCE_HIGH))
        WatchService.channels(context)

        val sound = WatchService.soundUri(context)
        assertTrue(sound.toString().startsWith("android.resource://${context.packageName}/"))
        for (id in listOf(WatchService.CHANNEL_APPROVALS, WatchService.CHANNEL_NEEDS_YOU)) {
            val channel = manager.getNotificationChannel(id)
            assertEquals(sound, channel.sound)
            assertEquals(android.media.AudioAttributes.USAGE_NOTIFICATION, channel.audioAttributes.usage)
        }
        assertNull(manager.getNotificationChannel("approvals"))
        assertNull(manager.getNotificationChannel("needs_you"))
        // The lasting "watching" one stays silent.
        assertNull(manager.getNotificationChannel(WatchService.CHANNEL_WATCH).sound?.takeIf { it == sound })
    }

    @Test
    fun `a question in a terminal is a notification of the approvals' channel that keeps its text off a locked screen`() {
        val question = Alert.Question(4, "shop-api", TerminalPrompt("Run the tests?",
            listOf(PromptOption(1, "Yes", true), PromptOption(2, "No", false))))

        WatchService.post(context, question, "https://git.example.ts.net:443")

        val shown = manager.activeNotifications.single { it.id == WatchService.ALERT_ID }
        assertEquals(question.key, shown.tag)
        val notification = shown.notification
        assertEquals(WatchService.CHANNEL_APPROVALS, notification.channelId)
        assertEquals("shop-api", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Run the tests?", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(context.getString(R.string.approval_waiting),
            notification.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertNull(notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        // A tap opens its conversation.
        assertEquals(4, shadowOf(notification.contentIntent).savedIntent.getIntExtra(WatchService.EXTRA_CONVERSATION, -1))
    }

    @Test
    fun `a used up limit of one model names the model`() {
        assertEquals(context.getString(R.string.usage_limit_5h), WatchService.usageLimitText(context, Alert.UsageLimit("5h", null)))
        assertEquals("Opus: " + context.getString(R.string.usage_limit_7d),
            WatchService.usageLimitText(context, Alert.UsageLimit("7d", null, "Opus")))
        assertEquals("", WatchService.usageLimitText(context, Alert.UsageLimit("monthly", null)))
    }

    @Test
    fun `an app file that can't be read is a message, not a crash, and leaves no session behind`() {
        ApkInstaller.install(context, File(context.cacheDir, "missing.apk"))

        assertNotNull(ApkInstaller.problem.value)
        assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
    }

    @Test
    fun `an app file that can be read is handed to the system without a message`() {
        val apk = File(context.cacheDir, "ccc.apk").apply { writeBytes(ByteArray(16)) }

        ApkInstaller.install(context, apk)

        assertNull(ApkInstaller.problem.value)
    }
}
