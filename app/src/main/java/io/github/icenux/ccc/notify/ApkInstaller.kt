package io.github.icenux.ccc.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import io.github.icenux.ccc.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * Installs the downloaded app with the system's PackageInstaller: the system asks the person
 * (once more) and the outcome comes back to [InstallResultReceiver] — so a failure is told, not silent.
 */
object ApkInstaller {
    const val ACTION = "io.github.icenux.ccc.INSTALL_RESULT"

    /** What went wrong (or null): the app shows it as a message. */
    val problem = MutableStateFlow<String?>(null)

    /**
     * The system's confirmation screen for the install. The app's window opens it (see MainActivity): a
     * receiver starting an activity is a "background start", which MIUI/HyperOS blocks silently
     * (the update then did nothing at all).
     */
    val confirm = MutableSharedFlow<Intent>(extraBufferCapacity = 1)

    /**
     * Hands [apk] to the system. Never throws: a file that can't be read, no room for the copy or a refusal
     * of the system ends in [problem]. It copies the whole file, so off the main thread there is [installOffMain].
     */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        var id: Int? = null
        try {
            val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            id = session
            installer.openSession(session).use { open ->
                apk.inputStream().use { input ->
                    open.openWrite("ccc.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        open.fsync(output)
                    }
                }
                // Explicit: the receiver has no intent filter, so an intent with only the action and the package
                // finds nobody — and the system's "Install?" screen (STATUS_PENDING_USER_ACTION) never came.
                val result = PendingIntent.getBroadcast(
                    context, session, Intent(context, InstallResultReceiver::class.java).setAction(ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                open.commit(result.intentSender)
            }
        } catch (e: Exception) {
            // IOException (the file, the disk), SecurityException, or what a vendor's installer throws instead.
            id?.let { runCatching { installer.abandonSession(it) } }
            problem.value = context.getString(R.string.app_install_failed, e.message ?: e.javaClass.simpleName)
        }
    }

    /** [install] on a background thread: the copy and its fsync take a while for a whole app. */
    suspend fun installOffMain(context: Context, apk: File) = withContext(Dispatchers.IO) { install(context, apk) }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let {
                    // The open app shows it; with no window to take it, fall back to starting it from here.
                    if (ApkInstaller.confirm.subscriptionCount.value > 0) ApkInstaller.confirm.tryEmit(it) else context.startActivity(it)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app is replaced and restarts
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                ApkInstaller.problem.value = context.getString(R.string.app_install_failed, "$why ($status)")
            }
        }
    }
}
