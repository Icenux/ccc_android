package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.Change
import io.github.icenux.ccc.data.Conversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs [work] for one value at a time. Values offered while it runs wait as one ([merge]d) for the next run, so a
 * burst of them costs one more run, not one each — and the last one is never lost. Not thread-safe: offered from
 * the scope's own (main) thread.
 */
internal class Conflated<T>(
    private val scope: CoroutineScope,
    private val merge: (T, T) -> T,
    private val work: suspend (T) -> Unit,
) {
    private var waiting: T? = null
    private var job: Job? = null

    fun offer(value: T) {
        waiting = waiting?.let { merge(it, value) } ?: value
        if (job?.isActive == true) return  // it takes what waits when it is done with the one before
        job = scope.launch {
            while (true) {
                val next = waiting ?: break
                waiting = null
                work(next)
            }
        }
    }

    /** Forget what waits and stop what runs (another server is in use). */
    fun cancel() {
        waiting = null
        job?.cancel()
        job = null
    }
}

/** Two changes of the events stream as one: everything either of them named, a removed conversation only as removed. */
internal fun mergeChanges(first: Change, second: Change): Change {
    val removed = (first.removed + second.removed).distinct()
    return Change(
        conversations = (first.conversations + second.conversations).distinct().filterNot { it in removed },
        removed = removed,
        update = first.update || second.update,
        pipelines = first.pipelines || second.pipelines,
    )
}

/** What of the main screen, besides the list of conversations itself, a change may have touched. */
internal data class ListFollowUp(
    /** The archive: a conversation came from it, went to it or is in it. */
    val archived: Boolean = false,
    /** Who waits for you: the approvals, the "needs you" list and the status's counts. */
    val attention: Boolean = false,
    /** The groups' names. */
    val groups: Boolean = false,
)

/**
 * What else to read after [change], given the list as it was ([before], [beforeArchived]) and as it is now ([after]).
 * While Claude writes, ccc reports a change every second — the transcript grew — and nothing but the conversation's
 * own row is different then: reading the archive, the approvals, the waiting list and the groups each time was most
 * of the seven requests per event.
 */
internal fun listFollowUp(
    change: Change,
    before: List<Conversation>,
    beforeArchived: List<Conversation>,
    after: List<Conversation>,
): ListFollowUp {
    if (change.removed.isNotEmpty()) return ListFollowUp(archived = true, attention = true, groups = true)
    var follow = ListFollowUp()
    for (id in change.conversations) {
        val old = before.firstOrNull { it.id == id }
        val new = after.firstOrNull { it.id == id }
        if (old == null || new == null || beforeArchived.any { it.id == id }) {
            // New, archived, restored, or one of the archive: every list may be another.
            return ListFollowUp(archived = true, attention = true, groups = true)
        }
        // Still asking: one more approval of the same conversation changes no row, only the approvals.
        if (new.needsApproval || steady(old) != steady(new)) follow = follow.copy(attention = true)
        if (old.group != new.group) follow = follow.copy(groups = true)
    }
    return follow
}

/** A conversation's row without what changes all the time while it works (and says nothing about who waits). */
private fun steady(c: Conversation): Conversation =
    c.copy(tokensToday = 0, updatedAt = null, git = null, goal = null, context = null, model = null)
