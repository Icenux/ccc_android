package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageMergeTest {
    private fun messages(range: IntRange) = range.map { Message(it, "assistant_text", "m$it") }

    @Test
    fun newMessagesFollowTheShownOnes() {
        assertEquals(messages(0..5), appendNewer(messages(0..3), messages(4..5)))
    }

    @Test
    fun aMessageIsNeverThereTwice() {
        // Two reloads that asked for the same "after": the second answer is what the first one appended already.
        val once = appendNewer(messages(0..3), messages(4..5))!!
        assertEquals(messages(0..5), appendNewer(once, messages(4..5)))
        assertEquals(messages(0..6), appendNewer(once, messages(4..6)))
    }

    @Test
    fun nothingNewKeepsWhatIsShown() {
        assertEquals(messages(0..3), appendNewer(messages(0..3), emptyList()))
    }

    @Test
    fun theFirstLoadIsTheAnswerItself() {
        assertEquals(messages(7..9), appendNewer(emptyList(), messages(7..9)))
    }

    @Test
    fun aHoleBetweenThemIsNotAppended() {
        // More arrived than one answer holds: the server sent only the newest, 4 … 9 are missing.
        assertNull(appendNewer(messages(0..3), messages(10..12)))
    }

    @Test
    fun olderMessagesGoInFrontOnce() {
        assertEquals(messages(0..9), prependOlder(messages(5..9), messages(0..4)))
        assertEquals(messages(0..9), prependOlder(messages(5..9), messages(0..6)))
        assertEquals(emptyList<Message>(), prependOlder(emptyList(), messages(0..4)))
    }
}
