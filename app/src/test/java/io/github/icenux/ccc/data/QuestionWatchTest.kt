package io.github.icenux.ccc.data

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which terminals are read for a question while the app is closed, and what is made of them. */
class QuestionWatchTest {
    private val menu = "│ Run the tests?\n│\n│ ❯ 1. Yes\n│   2. No\n"
    private val quiet = "> \n"

    private var list = listOf(conversation(1, "shop"), conversation(2, "docs"), conversation(3, "batch", mode = "headless"),
        conversation(4, "old", archived = true))
    private val screens = mutableMapOf(1 to quiet, 2 to quiet)
    private val failing = mutableMapOf<Int, IOException>()
    private var listFails = false
    private var listed = 0
    private val read = mutableListOf<Int>()

    private val watch = QuestionWatch(
        conversations = { listed++; if (listFails) throw IOException("offline") else list },
        screen = { id ->
            read += id
            failing[id]?.let { throw it }
            screens[id] ?: throw ApiException(409, "Its Claude Code isn't running.", fromCcc = true)
        },
    )

    private fun conversation(id: Int, name: String, mode: String = "interactive", archived: Boolean = false) =
        Conversation(id, name, "/projekty/$name", "idle", mode, archived = archived)

    private fun look(change: Change?) = runBlocking { watch.look(change) }.map { it.conversationId }

    @Test
    fun `a look at everything reads the terminal of every conversation that has one`() {
        screens[2] = menu
        assertEquals(listOf(2), look(null))
        // Not the headless one, not the archived one.
        assertEquals(listOf(1, 2), read)
        val question = runBlocking { watch.look(null) }.single()
        assertEquals("docs", question.name)
        assertEquals("Run the tests?", question.prompt.question)
    }

    @Test
    fun `an event reads only the conversations it names`() {
        look(null)
        read.clear()
        screens[1] = menu
        assertEquals(emptyList<Int>(), look(Change(conversations = listOf(2))))
        assertEquals(listOf(2), read)
        assertEquals(listOf(1), look(Change(conversations = listOf(1))))
        // The list of conversations was asked for once: for what the events name it is not needed again.
        assertEquals(1, listed)
        // An event about something else (a headless conversation, a new ccc version) reads nothing.
        read.clear()
        assertEquals(listOf(1), look(Change(conversations = listOf(3))))
        assertEquals(listOf(1), look(Change(update = true)))
        assertEquals(emptyList<Int>(), read)
    }

    @Test
    fun `a question answered or a conversation gone is no question any more`() {
        screens[1] = menu
        screens[2] = menu
        assertEquals(listOf(1, 2), look(null))
        screens[1] = quiet
        assertEquals(listOf(2), look(Change(conversations = listOf(1))))
        assertEquals(emptyList<Int>(), look(Change(removed = listOf(2))))
        // Its Claude Code ended (ccc says so): none either.
        screens[1] = menu
        assertEquals(listOf(1), look(Change(conversations = listOf(1))))
        screens.remove(1)
        assertEquals(emptyList<Int>(), look(Change(conversations = listOf(1))))
    }

    @Test
    fun `the first event and a conversation not heard of yet look at everything`() {
        screens[2] = menu
        assertEquals(listOf(2), look(Change(conversations = listOf(1))))
        assertEquals(listOf(1, 2), read)
        list = list + conversation(5, "new")
        screens[5] = menu
        assertEquals(listOf(2, 5), look(Change(conversations = listOf(5))))
        assertEquals(2, listed)
    }

    @Test
    fun `a lost connection answers no question`() {
        screens[1] = menu
        assertEquals(listOf(1), look(null))
        failing[1] = IOException("offline")
        assertEquals(listOf(1), look(Change(conversations = listOf(1))))
        // Something else answering in ccc's place (a proxy) says nothing about the terminal either.
        failing[1] = ApiException(502, "HTTP 502")
        assertEquals(listOf(1), look(Change(conversations = listOf(1))))
        listFails = true
        assertEquals(listOf(1), look(null))
        listFails = false
        failing.clear()
        screens[1] = quiet
        assertEquals(emptyList<Int>(), look(null))
    }

    @Test
    fun `which conversations have a terminal is known from the last look at all of them`() {
        assertFalse(watch.hasTerminal(1))  // nothing is known yet
        look(null)
        assertTrue(watch.hasTerminal(1))
        assertFalse(watch.hasTerminal(3))  // headless
        assertFalse(watch.hasTerminal(4))  // archived
        assertFalse(watch.hasTerminal(9))
        watch.forget()
        assertFalse(watch.hasTerminal(1))
    }

    @Test
    fun `a conversation is looked at once more only after the events about it stopped`() = runBlocking {
        val pauses = mutableListOf<CompletableDeferred<Unit>>()
        val looked = mutableListOf<Int>()
        val late = LateLook(this, { CompletableDeferred<Unit>().also { pauses += it }.await() }) { looked += it }
        late.after(listOf(1))
        yield()
        // Another event about it: the wait starts anew, the first one comes to nothing.
        late.after(listOf(1))
        yield()
        pauses[0].complete(Unit)
        yield()
        assertEquals(emptyList<Int>(), looked)
        pauses[1].complete(Unit)
        yield()
        assertEquals(listOf(1), looked)
        // Each waits on its own; one that is gone is not looked at.
        late.after(listOf(2, 3))
        yield()
        late.forget(listOf(2))
        pauses.drop(2).forEach { it.complete(Unit) }
        yield()
        assertEquals(listOf(1, 3), looked)
    }

    @Test
    fun `after forgetting, the next look reads everything again`() {
        look(null)
        watch.forget()
        read.clear()
        screens[2] = menu
        assertEquals(listOf(2), look(Change(conversations = listOf(1))))
        assertEquals(listOf(1, 2), read)
    }
}
