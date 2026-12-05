package io.github.icenux.ccc.ui

import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.ApiException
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

/**
 * ccc itself did not answer [failure]: the network, or something standing in ccc's place (a proxy, a captive
 * portal — #37). ccc's own answer, even an error, means it is there.
 */
internal fun unreached(failure: Exception): Boolean = failure is IOException && (failure !is ApiException || !failure.fromCcc)

/**
 * What the person is told of [failure]: one of the app's texts, or null for ccc's own words (the exception's
 * message). Only ccc's own 401 says this phone was signed out; a 401 of anything else is a ccc that wasn't reached.
 */
internal fun failureText(failure: Exception): Int? = when {
    failure is ApiException && failure.code == 401 -> if (failure.fromCcc) R.string.error_token else R.string.error_network
    failure is ApiException && failure.message != null -> null
    // The server answered, but with something this app cannot read (an older or newer ccc).
    failure is SerializationException -> R.string.error_unreadable
    else -> R.string.error_network
}
