package io.github.icenux.ccc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListFilterTest {
    private fun conversation(name: String, status: String = "idle", approval: Boolean = false, unseen: Boolean = false) =
        Conversation(1, name, "/home/you/projekty/$name", status, "interactive", needsApproval = approval, unseen = unseen)

    @Test
    fun `words match name and folder without case or diacritics`() {
        val filter = ListFilter.of(emptySet(), "PROJEKTY Šop")
        assertTrue(filter.matches(conversation("šop-api")))
        assertFalse(filter.matches(conversation("docs")))
    }

    @Test
    fun `markers are any of those states`() {
        val filter = ListFilter.of(setOf('!', '?'), "api")
        assertEquals(setOf('!', '?'), filter.states)
        assertTrue(filter.matches(conversation("api", status = "running")))
        assertTrue(filter.matches(conversation("api", approval = true)))
        assertFalse(filter.matches(conversation("api")))
        assertFalse(filter.matches(conversation("web", status = "running")))
        assertTrue(ListFilter.of(setOf('x'), "").matches(conversation("a", status = "blocked_error")))
        assertTrue(ListFilter.of(setOf('*'), "").matches(conversation("a", unseen = true)))
        assertFalse(ListFilter.of(emptySet(), " ").active)
    }

    @Test
    fun `a conversation whose terminal Claude works counts as running, whatever the queue's state`() {
        val busy = Conversation(1, "api", "/p/api", "idle", "interactive", liveBusy = true)
        assertEquals(ConversationStatus.RUNNING, busy.state)
        assertTrue(ListFilter.of(setOf('!'), "").matches(busy))
        // As ccc's own filter and its overview ("working"): the stored state doesn't hide that Claude works.
        for (status in listOf("blocked_error", "waiting_retry", "paused_limit")) {
            val stored = busy.copy(status = status)
            assertEquals(ConversationStatus.RUNNING, stored.state)
            assertTrue(ListFilter.of(setOf('!'), "").matches(stored))
            // "Stopped on an error" goes by the queue's own state, there as here.
            assertEquals(status == "blocked_error", ListFilter.of(setOf('x'), "").matches(stored))
        }
        assertEquals(ConversationStatus.BLOCKED_ERROR, busy.copy(status = "blocked_error", liveBusy = false).state)
        assertEquals(ConversationStatus.IDLE, busy.copy(liveBusy = false).state)
        assertEquals(ConversationStatus.RUNNING, ConversationDetail(1, "api", "/p", "idle", "interactive", liveBusy = true).state)
    }

    @Test
    fun `picked states and typed words are kept apart - x is a word then`() {
        val filter = ListFilter.of(setOf('?'), "x Api")
        assertEquals(setOf('?'), filter.states)
        assertEquals(listOf("x", "api"), filter.words)
        assertTrue(ListFilter.of(emptySet(), "x").matches(conversation("xray")))
        assertFalse(ListFilter.of(emptySet(), "x").matches(conversation("api")))
    }

    @Test
    fun `a mention is an at that starts a word`() {
        assertEquals(5 to "src/li", mentionAt("Look @src/li"))
        assertEquals(0 to "", mentionAt("@"))
        assertNull(mentionAt("mail me@example.com"))
        assertNull(mentionAt("@src done"))
    }
}
