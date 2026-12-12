package io.github.icenux.ccc.notify

import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The app updates itself (#137): the installer's answer reaches InstallResultReceiver. Up to 0.2.6 it was sent to an
 * intent with only the action and the package, which a receiver without an intent filter never gets — the system's
 * "Install?" screen never came and the update did nothing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ApkInstallerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun `the installer's answer goes to the receiver and a refusal is told`() {
        ApkInstaller.problem.value = null
        val apk = folder.newFile("ccc.apk").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        ApkInstaller.install(context, apk)
        val installer = context.packageManager.packageInstaller
        val session = installer.allSessions.single()
        shadowOf(installer).setSessionFails(session.sessionId)
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(ApkInstaller.problem.value)
        ApkInstaller.problem.value = null
    }

    @Test
    fun `the system's confirmation is handed to the open app`() = runBlocking {
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        val got = launch { assertEquals(confirm.action, withTimeout(5000) { ApkInstaller.confirm.first() }.action) }
        while (ApkInstaller.confirm.subscriptionCount.value == 0) kotlinx.coroutines.yield()
        InstallResultReceiver().onReceive(context, Intent(ApkInstaller.ACTION)
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, confirm))
        got.join()
        assertNull(ApkInstaller.problem.value)
    }

    @Test
    fun `a file that can't be read is told, nothing is left half done`() {
        ApkInstaller.problem.value = null
        ApkInstaller.install(context, java.io.File(folder.root, "missing.apk"))
        assertNotNull(ApkInstaller.problem.value)
        assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
        ApkInstaller.problem.value = null
    }
}
