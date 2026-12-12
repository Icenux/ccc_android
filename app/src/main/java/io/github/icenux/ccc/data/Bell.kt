package io.github.icenux.ccc.data

/** What the bell lists (#130): everything that waits for you now, each leading where it is dealt with. */
sealed interface BellItem {
    val key: String

    /** A tool waiting for approval: decided right in the bell. */
    data class Approval(val permission: Permission) : BellItem {
        override val key get() = "p:${permission.id}"
    }

    /** Claude Code asks in its terminal. */
    data class Question(val question: Alert.Question) : BellItem {
        override val key get() = question.key
    }

    /** A conversation that needs you for another reason: an error, a limit, a finished reply not seen yet. */
    data class NeedsYou(val waiting: Waiting) : BellItem {
        override val key get() = "w:${waiting.conversationId}:${waiting.kind}"
    }

    /** The account is out of one of its limits. */
    data class Limit(val limit: Alert.UsageLimit) : BellItem {
        override val key get() = limit.key
    }

    /** A new ccc version. */
    data class Update(val version: String?) : BellItem {
        override val key get() = "u"
    }
}

object Bell {
    /** Most urgent first, as ccc orders what needs you. */
    private val ORDER = listOf("error", "limit", "done")

    /**
     * What waits now. It is read from ccc's state, not kept: a thing dealt with anywhere (an approval decided at the
     * computer, a finished conversation opened from the list) is gone from the bell with the next change.
     */
    fun items(
        permissions: List<Permission>,
        questions: List<Alert.Question>,
        waiting: List<Waiting>,
        usage: Usage?,
        update: UpdateInfo?,
    ): List<BellItem> =
        permissions.map(BellItem::Approval) +
            questions.map(BellItem::Question) +
            waiting.filter { it.kind != "approval" }.sortedBy { ORDER.indexOf(it.kind).let { i -> if (i < 0) ORDER.size else i } }
                .map(BellItem::NeedsYou) +
            Alerts.exhausted(usage).filterIsInstance<Alert.UsageLimit>().map(BellItem::Limit) +
            listOfNotNull(update?.takeIf { it.available }?.let { BellItem.Update(it.offered) })

    /** Whether something in it is urgent: the badge is red then, else quiet. */
    fun urgent(items: List<BellItem>): Boolean =
        items.any { it is BellItem.Approval || it is BellItem.Question || (it is BellItem.NeedsYou && it.waiting.kind == "error") }
}
