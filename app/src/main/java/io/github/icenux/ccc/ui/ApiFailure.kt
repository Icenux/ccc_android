package io.github.icenux.ccc.ui

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/**
 * Runs a call to a server; null when it went through, else why it did not: the network or the server's refusal (an
 * [IOException]), or an answer this app cannot read (a [SerializationException] — an older or newer ccc, or something
 * else answering at that address). The one place that knows what a call can fail with: the copies of this written by
 * hand caught only the first and the app crashed on the second. Cancelling is no failure and goes on.
 */
internal suspend fun apiFailure(block: suspend () -> Unit): Exception? = try {
    block()
    null
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    e
} catch (e: SerializationException) {
    e
}
