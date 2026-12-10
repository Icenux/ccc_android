package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.Change
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.Group
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangeFlowTest {
    private fun conversation(id: Int, status: String = "running", tokens: Long = 0, approval: Boolean = false, group: Group? = null) =
        Conversation(id, "proj", "/home/user/projekty/proj", status, "headless", tokensToday = tokens, needsApproval = approval, group = group)

    @Test
    fun `changes are merged, a removed conversation is only removed`() {
        val merged = mergeChanges(Change(conversations = listOf(1, 2)), Change(conversations = listOf(2, 3), removed = listOf(1), update = true))
        assertEquals(Change(conversations = listOf(2, 3), removed = listOf(1), update = true), merged)
    }

    @Test
    fun `a change of the workflows stays when merged`() {
        assertEquals(Change(pipelines = true), mergeChanges(Change(pipelines = true), Change()))
        assertEquals(Change(conversations = listOf(1), pipelines = true), mergeChanges(Change(conversations = listOf(1)), Change(pipelines = true)))
    }

    @Test
    fun `values offered while one is worked on wait as one, and the last is not lost`() = runBlocking {
        val worked = mutableListOf<List<Int>>()
        val gate = CompletableDeferred<Unit>()
        val flow = Conflated<List<Int>>(this, { a, b -> a + b }) { value ->
            worked += value
            if (value == listOf(1)) gate.await()
        }
        flow.offer(listOf(1))
        yield()  // the first one is being worked on
        flow.offer(listOf(2))
        flow.offer(listOf(3))
        flow.offer(listOf(4))
        gate.complete(Unit)
        yield()
        yield()
        assertEquals(listOf(listOf(1), listOf(2, 3, 4)), worked)
        // Done: the next one starts a run of its own.
        flow.offer(listOf(5))
        yield()
        assertEquals(listOf(5), worked.last())
    }

    @Test
    fun `a cancelled flow forgets what waited and works again`() = runBlocking {
        val worked = mutableListOf<Int>()
        val gate = CompletableDeferred<Unit>()
        val flow = Conflated<Int>(this, { a, b -> a + b }) { value ->
            if (value == 1) gate.await()
            worked += value
        }
        flow.offer(1)
        yield()
        flow.offer(2)
        flow.cancel()
        yield()
        flow.offer(7)
        yield()
        assertEquals(listOf(7), worked)
    }

    @Test
    fun `a transcript that only grew asks for nothing but the list`() {
        val before = listOf(conversation(1, tokens = 10), conversation(2))
        val after = listOf(conversation(1, tokens = 25), conversation(2))
        assertEquals(ListFollowUp(), listFollowUp(Change(conversations = listOf(1)), before, emptyList(), after))
    }

    @Test
    fun `another state or a waiting approval asks for who waits`() {
        val before = listOf(conversation(1))
        assertEquals(ListFollowUp(attention = true),
            listFollowUp(Change(conversations = listOf(1)), before, emptyList(), listOf(conversation(1, status = "idle"))))
        // Still asking: a second approval changes no row.
        val asking = listOf(conversation(1, approval = true))
        assertEquals(ListFollowUp(attention = true), listFollowUp(Change(conversations = listOf(1)), asking, emptyList(), asking))
    }

    @Test
    fun `another group asks for the groups`() {
        val before = listOf(conversation(1))
        val after = listOf(conversation(1, group = Group("own:a", "a")))
        assertEquals(ListFollowUp(attention = true, groups = true), listFollowUp(Change(conversations = listOf(1)), before, emptyList(), after))
    }

    @Test
    fun `new, removed, archived and restored conversations ask for everything`() {
        val all = ListFollowUp(archived = true, attention = true, groups = true)
        val one = listOf(conversation(1))
        assertEquals(all, listFollowUp(Change(conversations = listOf(2)), one, emptyList(), one + conversation(2)))  // new
        assertEquals(all, listFollowUp(Change(removed = listOf(1)), one, emptyList(), emptyList()))
        assertEquals(all, listFollowUp(Change(conversations = listOf(1)), one, emptyList(), emptyList()))  // archived
        assertEquals(all, listFollowUp(Change(conversations = listOf(1)), emptyList(), one, one))  // restored
        assertEquals(all, listFollowUp(Change(conversations = listOf(1)), emptyList(), one, emptyList()))  // in the archive
    }
}
