package io.github.icenux.ccc.data

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Finds the questions Claude Code asks in its terminal (a choice, a plan, its own permission dialog) while the
 * app is closed. ccc knows nothing about them — they don't go through its approvals — so they are read from the
 * screens, as the open app does ([TerminalPrompts]). To keep that cheap, only a conversation the event stream
 * named is looked at; every one with a terminal only when asked for all ([look] with null: the stream has just
 * opened, or the look made now and then). A dialog drawn a moment after the event that told of it is found by
 * one more look once the conversation went quiet ([LateLook]), at the latest by the look made now and then.
 *
 * [conversations] and [screen] are ccc's API (CccApi.conversations, CccApi.terminal).
 */
class QuestionWatch(
    private val conversations: suspend () -> List<Conversation>,
    private val screen: suspend (id: Int) -> String,
) {
    /** The conversations of the last look at all of them; null before the first one. */
    @Volatile
    private var known: Map<Int, Conversation>? = null
    private var asking: Map<Int, Alert.Question> = emptyMap()

    /**
     * The questions waiting now. [change]: what the event stream told (only its conversations are read again);
     * null looks at every conversation that has a terminal.
     */
    suspend fun look(change: Change?): List<Alert.Question> {
        val before = known
        // A conversation nobody has heard of is new: whether it has a terminal is in the list.
        val all = change == null || before == null || change.conversations.any { it !in before }
        val now = if (all) {
            try {
                conversations().associateBy { it.id }
            } catch (e: IOException) {
                // Nothing new is known: what was asked stays as it was (a lost connection answers no question).
                return asking.values.toList()
            }
        } else {
            before - change.removed.toSet()
        }
        known = now
        val read = if (all) now.keys else change.conversations.toSet()
        val found = asking.filterKeys { it in now && it !in read }.toMutableMap()
        for (c in now.values) {
            if (c.id !in read || !withTerminal(c)) continue
            question(c)?.let { found[c.id] = it }
        }
        asking = found
        return found.values.sortedBy { it.conversationId }
    }

    /** Nothing is known any more (the questions were switched off): the next [look] reads every terminal. */
    fun forget() {
        known = null
        asking = emptyMap()
    }

    /** Is [id] a conversation whose terminal is read, as far as the last look at all of them knows? */
    fun hasTerminal(id: Int): Boolean = known?.get(id)?.let(::withTerminal) ?: false

    private fun withTerminal(c: Conversation) = !c.archived && c.deliveryMode in WITH_TERMINAL

    private suspend fun question(c: Conversation): Alert.Question? =
        try {
            TerminalPrompts.detect(screen(c.id))?.let { Alert.Question(c.id, c.name, it) }
        } catch (e: IOException) {
            // ccc's own answer (its Claude Code isn't running): no question. Anything else is the connection:
            // nothing was learnt, so a question shown stays.
            if (e is ApiException && e.fromCcc) null else asking[c.id]
        }

    private companion object {
        /** The delivery modes in which ccc itself keeps a Claude Code terminal (ccc's DeliveryMode.managed). */
        val WITH_TERMINAL = setOf("interactive", "remote_control")
    }
}

/**
 * One more look at a conversation once the events about it stopped. Claude Code tells ccc that it waits a moment
 * before it draws its dialog, so the terminal read at that event shows none yet — and with no event after it, the
 * question was found only by the look made every minute. While events keep coming (Claude writes: one a second)
 * nothing is read; each conversation waits on its own, so a busy one doesn't hold back a quiet one.
 *
 * [pause]: how long a conversation has to be quiet; [look] reads it.
 */
class LateLook(
    private val scope: CoroutineScope,
    private val pause: suspend () -> Unit,
    private val look: suspend (id: Int) -> Unit,
) {
    private val waiting = mutableMapOf<Int, Job>()

    /** An event named [conversations]: each is looked at after a [pause] in which no other event names it. */
    @Synchronized
    fun after(conversations: Collection<Int>) {
        for (id in conversations) {
            waiting.remove(id)?.cancel()
            lateinit var job: Job
            // Started only once it is in [waiting]: it takes itself out of there before it looks.
            job = scope.launch(start = CoroutineStart.LAZY) {
                pause()
                if (taken(id, job)) look(id)
            }
            waiting[id] = job
            job.start()
        }
    }

    /** [conversations] are gone: nothing of them is looked at. */
    @Synchronized
    fun forget(conversations: Collection<Int>) {
        conversations.forEach { waiting.remove(it)?.cancel() }
    }

    /** The wait is over: from here on a new event starts a wait of its own and doesn't stop the look under way. */
    @Synchronized
    private fun taken(id: Int, job: Job): Boolean = (waiting[id] === job).also { if (it) waiting.remove(id) }
}
