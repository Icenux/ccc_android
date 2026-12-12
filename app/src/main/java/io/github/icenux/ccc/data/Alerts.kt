package io.github.icenux.ccc.data

/** What to tell the phone about: an approval to answer, or a conversation that needs you. */
sealed interface Alert {
    /** Stable across checks: the same alert is shown once. */
    val key: String

    /** Which of the user's choices (AlertKind) covers it. */
    val kind: String

    data class Approval(val permission: Permission) : Alert {
        override val key get() = "p:${permission.id}"
        override val kind get() = AlertKind.APPROVAL
    }

    data class NeedsYou(val waiting: Waiting) : Alert {
        override val key get() = "w:${waiting.conversationId}:${waiting.kind}"
        override val kind get() = waiting.kind
    }

    /**
     * Claude Code asks in its terminal (a choice, a plan): once per question, as it reads on the screen — the
     * next question of the same conversation is another alert. Switched on and off with the approvals.
     */
    data class Question(val conversationId: Int, val name: String, val prompt: TerminalPrompt) : Alert {
        override val key get() = "q:$conversationId:${(prompt.question + prompt.options.joinToString { it.label }).hashCode()}"
        override val kind get() = AlertKind.APPROVAL
    }

    /**
     * The account itself is out of usage in one limit: once per exhausted limit. [window] is "5h", "7d", or
     * Anthropic's name of a kind the app doesn't know; [model] is set for the limit of one model only.
     */
    data class UsageLimit(val window: String, val resetsAt: String?, val model: String? = null) : Alert {
        override val key get() = listOfNotNull("l", window, model).joinToString(":")
        override val kind get() = AlertKind.LIMIT
    }

    /** A new ccc version: once per version ([head]); [version] is null from an older ccc that doesn't say. */
    data class Update(val version: String?, val head: String) : Alert {
        override val key get() = "u:$head"
        override val kind get() = AlertKind.UPDATE
    }
}

/** The kinds of notification the user can switch on and off in the settings. */
object AlertKind {
    const val APPROVAL = "approval"
    const val DONE = "done"
    const val ERROR = "error"
    const val LIMIT = "limit"
    const val UPDATE = "update"

    val ALL = listOf(APPROVAL, DONE, ERROR, LIMIT, UPDATE)
    val DEFAULT: Set<String> = ALL.toSet()
}

/** The outcome of one check: alerts to show, and keys of shown ones that are over (to take away). */
data class AlertChanges(val show: List<Alert>, val gone: Set<String>)

/**
 * Which alerts are new since the last check. An approval is an alert of
 * its own, a question in a terminal too; a conversation needing you for something else (an error, a
 * limit, a finished reply) is one per conversation and kind — shown again
 * only after it stopped needing you.
 */
object Alerts {
    fun changes(
        permissions: List<Permission>,
        waiting: List<Waiting>,
        shown: Set<String>,
        update: UpdateInfo? = null,
        kinds: Set<String> = AlertKind.DEFAULT,
        usage: Usage? = null,
        questions: List<Alert.Question> = emptyList(),
    ): AlertChanges {
        val news = update?.takeIf { it.available && !it.remoteHead.isNullOrEmpty() }?.let { listOf(Alert.Update(it.offered, it.remoteHead!!)) }
            .orEmpty()
        val now = (permissions.map(Alert::Approval) + questions + waiting.filter { it.kind != "approval" }.map(Alert::NeedsYou) + news +
            exhausted(usage))
            // A kind the app doesn't know is never switched off.
            .filter { it.kind in kinds || it.kind !in AlertKind.ALL }
        val keys = now.map { it.key }.toSet()
        return AlertChanges(show = now.filter { it.key !in shown }, gone = shown - keys)
    }

    /**
     * The limits that are used up (100 %), whether or not any conversation hit one: those that apply to the
     * account now ([Usage.applying] — a model's own limit too, and none that Anthropic lists but doesn't apply).
     * With usage credits the account goes on past them, so nothing is out (as ccc's limits.exhausted_until).
     */
    internal fun exhausted(usage: Usage?): List<Alert> {
        if (usage == null || usage.credits) return emptyList()
        return usage.applying.filter { it.percent >= 100.0 }.map { limit ->
            val window = when {
                limit.kind == LimitUsage.SESSION -> "5h"
                limit.kind.startsWith("weekly") -> "7d"
                else -> limit.kind
            }
            Alert.UsageLimit(window, limit.resetsAt, limit.model)
        }.distinctBy { it.key }
    }
}
