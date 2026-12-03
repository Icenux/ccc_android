package io.github.icenux.ccc.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NewConversationStateTest {
    @Test
    fun listsOfOneAccountAreNotTakenForAnothers() {
        // Each Claude account has its own sessions, MCP servers and agents: a list loaded for one is not another's.
        val path = "/home/you/projects/shop"
        assertNotEquals(NewConversationState(account = "work").loadedFor(path), NewConversationState(account = "").loadedFor(path))
        assertNotEquals(NewConversationState(account = "work").loadedFor(path), NewConversationState().loadedFor("/other"))
        // Left out (the server's default account) is not "" (the account ccc was started with).
        assertNotEquals(NewConversationState().loadedFor(path), NewConversationState(account = "").loadedFor(path))
        assertEquals(NewConversationState(account = "work").loadedFor(path), NewConversationState(account = "work").loadedFor(path))
    }
}
