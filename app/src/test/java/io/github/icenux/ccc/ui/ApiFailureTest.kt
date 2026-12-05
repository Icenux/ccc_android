package io.github.icenux.ccc.ui

import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.ApiException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiFailureTest {
    @Test
    fun `a call that went through is no failure`() = runBlocking {
        assertNull(apiFailure {})
    }

    @Test
    fun `the network and an unreadable answer are both failures, not crashes`() = runBlocking {
        val network = IOException("down")
        val unreadable = SerializationException("not JSON")
        assertEquals(network, apiFailure { throw network })
        assertEquals(unreadable, apiFailure { throw unreadable })
    }

    @Test
    fun `cancelling goes on`() {
        assertThrows(CancellationException::class.java) { runBlocking { apiFailure { throw CancellationException("left") } } }
    }

    @Test
    fun `only ccc's own 401 says the phone was signed out`() {
        assertEquals(R.string.error_token, failureText(ApiException(401, "Sign in again.", fromCcc = true)))
        // A proxy or a captive portal in ccc's place (#37): ccc wasn't reached, the pairing is as it was.
        assertEquals(R.string.error_network, failureText(ApiException(401, "HTTP 401")))
        // ccc's own words for anything else.
        assertNull(failureText(ApiException(409, "A task is running.", fromCcc = true)))
        assertEquals(R.string.error_network, failureText(ApiException(200, null)))
        assertEquals(R.string.error_unreadable, failureText(SerializationException("not JSON")))
        assertEquals(R.string.error_network, failureText(IOException("down")))
    }

    @Test
    fun `an answer of something else than ccc is a ccc that wasn't reached`() {
        assertTrue(unreached(IOException("down")))
        assertTrue(unreached(ApiException(502, "HTTP 502")))
        assertTrue(unreached(ApiException(200, null)))
        assertFalse(unreached(ApiException(409, "A task is running.", fromCcc = true)))
        assertFalse(unreached(SerializationException("not JSON")))
    }
}
