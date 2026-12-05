package io.github.icenux.ccc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GoalClockTest {
    @Test
    fun `minutes and seconds, hours from an hour on`() {
        assertEquals("00:05", clock(5))
        assertEquals("59:59", clock(3599))
        assertEquals("1:00:00", clock(3600))
        assertEquals("24:00:05", clock(86_405))  // not "1440:05"
    }
}
