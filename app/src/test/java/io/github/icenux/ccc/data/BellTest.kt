package io.github.icenux.ccc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bell lists all that waits for you, most urgent first, read from ccc's state (#130). */
class BellTest {
    private val permission = Permission(1, 7, "Bash", conversation = "shop-api")
    private val question = Alert.Question(2, "docs-site", TerminalPrompt("Publish?", listOf(PromptOption(1, "Yes", true))))

    @Test
    fun everythingThatWaitsMostUrgentFirst() {
        val items = Bell.items(
            listOf(permission), listOf(question),
            listOf(Waiting(5, "infra", "done", "done"), Waiting(7, "shop-api", "approval", "waits"), Waiting(3, "data", "error", "error")),
            Usage(UsageWindow(100.0, "2026-12-11T15:00:00+00:00"), UsageWindow(20.0)),
            UpdateInfo(available = true, remoteHead = "abc", version = "0.2.0"),
        )
        assertEquals(
            listOf("p:1", question.key, "w:3:error", "w:5:done", "l:5h", "u"),
            items.map { it.key },
        )
    }

    @Test
    fun aFinishedConversationOpenedAnywhereIsGoneWithCcccsNextAnswer() {
        // ccc marks it seen when the app opens it (from the list too): its "done" is no longer in waiting.
        val before = Bell.items(emptyList(), emptyList(), listOf(Waiting(5, "infra", "done", "done")), null, null)
        val after = Bell.items(emptyList(), emptyList(), emptyList(), null, null)
        assertEquals(1, before.size)
        assertTrue(after.isEmpty())
    }

    @Test
    fun onlyApprovalsQuestionsAndErrorsAreUrgent() {
        assertTrue(Bell.urgent(listOf(BellItem.Question(question))))
        assertTrue(Bell.urgent(listOf(BellItem.NeedsYou(Waiting(3, "data", "error", "error")))))
        assertFalse(Bell.urgent(listOf(BellItem.NeedsYou(Waiting(5, "infra", "done", "done")), BellItem.Update("0.2.0"))))
    }
}
