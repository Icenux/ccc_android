package io.github.icenux.ccc.ui

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
}
