package io.github.icenux.ccc.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject

/** What ccc's API (src/ccc/api.py) returns; field names as in its JSON. */

@Serializable
data class Status(
    val version: String,
    val language: String,
    @SerialName("daemon_running") val daemonRunning: Boolean,
    val conversations: Int,
    val running: Int,
    @SerialName("needs_approval") val needsApproval: Int,
    /** A new ccc version on origin/main; null when ccc isn't looking. */
    val update: UpdateInfo? = null,
    /** ccc was upgraded under its running processes (apt upgrade): they run the old code until restarted. */
    @SerialName("restart_needed") val restartNeeded: Boolean = false,
) {
    /** [update] when it really is one: a look made before ccc was updated is none any more (#84). */
    val pendingUpdate: UpdateInfo? get() = update?.takeIf { it.isNewerThan(version) }

    /** What the update banner is about: [pendingUpdate], and as well an install that runs now or the last one that failed. */
    val shownUpdate: UpdateInfo? get() = update?.takeIf { it.installing != null || it.installError != null || it.isNewerThan(version) }
}

@Serializable
data class UpdateInfo(
    val available: Boolean = false,
    val behind: Int = 0,
    @SerialName("remote_head") val remoteHead: String? = null,
    val commits: List<String> = emptyList(),
    val error: String? = null,
    @SerialName("can_apply") val canApply: Boolean = false,
    val reason: String? = null,
    /** The release on offer ("1.2.3"); an older ccc, which counted commits, doesn't send it. */
    val version: String? = null,
    /** The ccc version that made the look. */
    val installed: String? = null,
    /** The version ccc is installing right now (an update started from here); null: none, or an older ccc. */
    val installing: String? = null,
    /** Why the last install did not make it, in ccc's words; null: none failed, or an older ccc. */
    @SerialName("install_error") val installError: String? = null,
) {
    /** The version on offer, or null when ccc doesn't say (an older ccc sends a commit in [remoteHead]). */
    val offered: String?
        get() = listOfNotNull(version, remoteHead).map { it.removePrefix("v") }.firstOrNull { Versions.parse(it) != null }

    /**
     * [available], and newer than every version known to run there ([running]: the status's, and [installed]):
     * right after an update ccc may still hand out its earlier look, which offers what is installed now (#84).
     */
    fun isNewerThan(running: String?): Boolean {
        if (!available) return false
        val new = offered ?: return true
        return listOfNotNull(running, installed).filter { Versions.parse(it) != null }.all { Versions.isNewer(new, it) }
    }
}

@Serializable
data class UpdateResult(val ok: Boolean = false, val message: String = "")

@Serializable
data class Group(val key: String, val title: String)

/** A conversation's state, as ccc's QueueStatus. */
enum class ConversationStatus {
    IDLE, RUNNING, WAITING_RETRY, BLOCKED_ERROR, PAUSED_LIMIT, UNKNOWN;

    companion object {
        fun of(value: String): ConversationStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * What ccc tells of a conversation both in the list ([Conversation]) and when it is opened ([ConversationDetail]):
 * ccc builds the second from the first, so what is made of these fields is here once.
 */
interface ConversationFields {
    val id: Int
    val name: String
    val path: String
    /** The queue's own state; [state] is the one to show. */
    val status: String
    val deliveryMode: String
    val archived: Boolean
    val paused: Boolean
    val pending: Int
    val unseen: Boolean
    val lastError: String?
    val nextRetryAt: String?
    val group: Group?
    /** An interactive Claude Code is working in its terminal (older ccc: absent = false). */
    val liveBusy: Boolean
    /** How full its context window is, from Claude Code's status line (older ccc / not reported: null). */
    val context: ContextFill?
    /** The model Claude Code works with, as its status line names it ("Opus 4.7"; not reported: null). */
    val model: String?
    /** The Claude account it runs under ("" = the one ccc was started with; an older ccc may not say: null). */
    val account: String?
    /** That account's colour, #rrggbb (none / older ccc: null): its name is shown in it, as in the TUI (ccc #362). */
    val accountColor: String?
    /** Tokens it used today. */
    val tokensToday: Long

    val state: ConversationStatus get() = effectiveState(status, liveBusy)

    /** [accountColor] as an opaque ARGB colour; null when there is none or it isn't #rrggbb. */
    val accountArgb: Int? get() = argbOf(accountColor)
}

@Serializable
data class Conversation(
    override val id: Int,
    override val name: String,
    override val path: String,
    override val status: String,
    @SerialName("delivery_mode") override val deliveryMode: String,
    override val archived: Boolean = false,
    override val paused: Boolean = false,
    @SerialName("auto_continue") val autoContinue: Boolean = true,
    override val pending: Int = 0,
    @SerialName("tokens_today") override val tokensToday: Long = 0,
    @SerialName("needs_approval") val needsApproval: Boolean = false,
    override val unseen: Boolean = false,
    @SerialName("last_error") override val lastError: String? = null,
    @SerialName("next_retry_at") override val nextRetryAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    override val group: Group? = null,
    val git: GitState? = null,
    val goal: GoalBrief? = null,
    @SerialName("live_busy") override val liveBusy: Boolean = false,
    override val context: ContextFill? = null,
    override val model: String? = null,
    override val account: String = "",
    @SerialName("account_color") override val accountColor: String? = null,
    /** The account it is about to move to once Claude is done (ccc #416; none asked for / older ccc: null). */
    @SerialName("switch_to") val switchTo: String? = null,
    /** May ccc move it to another account at a usage limit: true / false, null = as the settings say. */
    @SerialName("switch_account") val switchAccount: Boolean? = null,
) : ConversationFields

/** "#rrggbb" → opaque ARGB; null for anything else. */
fun argbOf(hex: String?): Int? =
    hex?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }

/** How full the context window is (percent 0–100), as Claude Code's status line reported it. */
@Serializable
data class ContextFill(
    val percent: Double,
    val tokens: Int? = null,
    val window: Int? = null,
) {
    /** 62 % */
    val text: String get() = "${percent.roundToInt()} %"

    /** 124k / 200k, or "" when the status line gave no sizes. */
    val sizes: String get() = if (tokens != null && window != null) "${compact(tokens)} / ${compact(window)}" else ""

    /** "", "warn" (over 80 %) or "danger" (over 90 %), like the limits. */
    val level: String get() = when { percent > 90 -> "danger"; percent > 80 -> "warn"; else -> "" }

    private fun compact(n: Int) = if (n >= 1000) "${(n + 500) / 1000}k" else n.toString()
}

/**
 * The queue's state, but a conversation whose terminal Claude is working counts as running whatever the queue
 * says — as everywhere in ccc: its list (layout.queue_marker), its filter (list_filter) and what it sends as the
 * overview's "now" (overview.state_of). This is the one place the app derives it, so the list, the "working"
 * filter and the Overview page never say the opposite of one conversation.
 */
fun effectiveState(status: String, liveBusy: Boolean): ConversationStatus =
    if (liveBusy) ConversationStatus.RUNNING else ConversationStatus.of(status)

/** Its latest goal loop for the list: while it runs and for a day after it ended (`goal` is null otherwise). */
@Serializable
data class GoalBrief(
    val id: Int,
    val status: String,
    @SerialName("status_label") val statusLabel: String = "",
    @SerialName("phase_label") val phaseLabel: String = "",
    val round: Int = 1,
    @SerialName("max_rounds") val maxRounds: Int = 1,
) {
    val running: Boolean get() = status == "running"
    val icon: String get() = when (status) { "running" -> "◎"; "passed" -> "✅"; "stopped" -> "■"; "error" -> "✖"; else -> "⛔" }
}

/** The folder's branch and what is uncommitted / ahead / behind (null counts: no base to compare). */
@Serializable
data class GitState(
    val branch: String? = null,
    val added: Int = 0,
    val removed: Int = 0,
    val ahead: Int? = null,
    val behind: Int? = null,
) {
    /** feature-x +12−3 ↑2 */
    val text: String get() = buildList {
        branch?.let { add(it) }
        val lines = (if (added > 0) "+$added" else "") + (if (removed > 0) "−$removed" else "")
        if (lines.isNotEmpty()) add(lines)
        if ((ahead ?: 0) > 0) add("↑$ahead")
        if ((behind ?: 0) > 0) add("↓$behind")
    }.joinToString(" ")
}

/** The folder cut from the front: …/projects/shop-api — the last two folders stay. */
fun shortPath(path: String): String {
    val parts = path.trimEnd('/').split('/').filter { it.isNotEmpty() }
    return if (parts.size <= 2) path else "…/" + parts.takeLast(2).joinToString("/")
}

@Serializable
data class Queued(
    val id: Int,
    val text: String,
    @SerialName("not_before") val notBefore: String? = null,
    /** ccc has taken it and waits for Claude Code to be free: it is on its way, not lost. */
    val sending: Boolean = false,
)

@Serializable
data class Permission(
    val id: Int,
    @SerialName("conversation_id") val conversationId: Int,
    val tool: String,
    val input: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: String? = null,
    /** The conversation's name (only in the list of every approval). */
    val conversation: String? = null,
)

@Serializable
data class ConversationDetail(
    override val id: Int,
    override val name: String,
    override val path: String,
    override val status: String,
    @SerialName("delivery_mode") override val deliveryMode: String,
    /** The Claude Code session whose transcript is shown; /clear makes a new one. */
    @SerialName("session_id") val sessionId: String? = null,
    override val archived: Boolean = false,
    override val paused: Boolean = false,
    override val pending: Int = 0,
    override val unseen: Boolean = false,
    @SerialName("last_error") override val lastError: String? = null,
    @SerialName("next_retry_at") override val nextRetryAt: String? = null,
    override val group: Group? = null,
    val flags: String = "",
    @SerialName("remote_control_url") val remoteControlUrl: String? = null,
    val queued: List<Queued> = emptyList(),
    val permissions: List<Permission> = emptyList(),
    @SerialName("live_busy") override val liveBusy: Boolean = false,
    override val context: ContextFill? = null,
    override val model: String? = null,
    override val account: String? = null,
    @SerialName("account_color") override val accountColor: String? = null,
    @SerialName("tokens_today") override val tokensToday: Long = 0,
    /** As [Conversation.switchTo]. */
    @SerialName("switch_to") val switchTo: String? = null,
) : ConversationFields

/** One transcript event: kind is "human", "assistant_text", "tool_call" or "tool_result". */
@Serializable
data class Message(
    val index: Int,
    val kind: String,
    val text: String,
    val time: String? = null,
    val detail: String? = null,
    /** How many pictures the message itself holds (pasted in the terminal, a screenshot Claude read; #113). */
    val images: Int = 0,
)

@Serializable
data class Messages(val total: Int, val messages: List<Message>)

@Serializable
data class UsageWindow(val percent: Double, @SerialName("resets_at") val resetsAt: String? = null)

@Serializable
data class ModelUsage(val model: String, val percent: Double, @SerialName("resets_at") val resetsAt: String? = null)

/**
 * One limit as Anthropic lists it for the account: [kind] is "session" (the 5-hour window), "weekly_all",
 * "weekly_scoped" (of one [model]) or whatever comes next; [active] says whether it applies now — which ones
 * exist and apply depends on the plan and can change.
 */
@Serializable
data class LimitUsage(
    val kind: String,
    val percent: Double,
    @SerialName("resets_at") val resetsAt: String? = null,
    val active: Boolean = true,
    val severity: String = "",
    /** The one model it is a limit of; null: of all of them. */
    val model: String? = null,
) {
    companion object {
        const val SESSION = "session"
        const val WEEKLY = "weekly_all"
        const val WEEKLY_MODEL = "weekly_scoped"
    }
}

@Serializable
data class Usage(
    @SerialName("five_hour") val fiveHour: UsageWindow? = null,
    @SerialName("seven_day") val sevenDay: UsageWindow? = null,
    @SerialName("per_model") val perModel: List<ModelUsage> = emptyList(),
    /** Whose limits these are ("" = the account ccc was started with; older ccc: null). */
    val account: String? = null,
    /** The plan as the account's login says (pro, max, …; unknown: ""). */
    val plan: String = "",
    /** The plan's tier as the login names it ("default_claude_max_20x"; unknown / older ccc: ""). */
    val tier: String = "",
    /** The plan's name as Claude Code shows it ("Ultra" where the login says "max"; unknown / older ccc: ""). */
    @SerialName("plan_name") val planName: String = "",
    /** Anthropic's own list of the account's limits; empty: not given (an older ccc, an older answer). */
    val limits: List<LimitUsage> = emptyList(),
    /** Usage credits carry the account on past its plan's limits: a limit at 100 % stops nothing. */
    val credits: Boolean = false,
) {
    /**
     * The limits that apply to the account now, as ccc itself takes them (src/ccc/limits.py): of Anthropic's list
     * only the active ones; without the list the windows, which is all an older ccc sends.
     */
    val applying: List<LimitUsage>
        get() = if (limits.isNotEmpty()) limits.filter { it.active } else windows

    /**
     * Every limit Anthropic lists for the account, the one binding now or not (#109): a Pro plan's 5-hour window
     * beside its weekly one (marked inactive while no session runs), a plan's weekly limit beside a model's own
     * week. Which ones there are is the plan's; without the list (an older ccc) the windows.
     */
    val shown: List<LimitUsage>
        get() = limits.ifEmpty { windows }

    private val windows: List<LimitUsage>
        get() = listOfNotNull(
            fiveHour?.let { LimitUsage(LimitUsage.SESSION, it.percent, it.resetsAt) },
            sevenDay?.let { LimitUsage(LimitUsage.WEEKLY, it.percent, it.resetsAt) },
        ) + perModel.map { LimitUsage(LimitUsage.WEEKLY_MODEL, it.percent, it.resetsAt, model = it.model) }

    /** The limit of [kind] over all models that applies now, or null (the plan has none such). */
    fun applying(kind: String): LimitUsage? = applying.firstOrNull { it.kind == kind && it.model == null }
}

@Serializable
data class LaunchOption(val key: String, val label: String)

/** POST /conversations/{id}/retry. */
@Serializable
data class Retried(val retried: Boolean = true)

@Serializable
data class LaunchGroup(
    val key: String,
    val title: String,
    val exclusive: Boolean,
    val required: Boolean,
    val options: List<LaunchOption>,
    /** The title's colour in the TUI's New conversation window, #rrggbb (Permissions, Model, Effort; older ccc: null). */
    val color: String? = null,
) {
    val argb: Int? get() = argbOf(color)
}

/** A Claude account a conversation can run under (ccc's Settings → Accounts; added only on the computer). */
@Serializable
data class Account(
    /** "" = the account ccc was started with. */
    val name: String,
    val label: String = "",
    /** "claude", or "command" for another agent started by a command. */
    val kind: String = "claude",
    /** #rrggbb or null: the names of its conversations are shown in it. */
    val color: String? = null,
    /** Whether its Claude Code reports the context fill to ccc (unknown, not Claude Code or older ccc: null). */
    val statusline: Boolean? = null,
) {
    val argb: Int? get() = argbOf(color)
}

/** POST /accounts/statusline. */
@Serializable
data class StatuslineConnected(val account: String = "", val statusline: Boolean = true)

/** GET /accounts: the accounts and the one preselected for new conversations. */
@Serializable
data class Accounts(val accounts: List<Account> = emptyList(), val default: String = "")

/** One account's usage limits for the Analytics (#109): [usage] null = ccc could not read them. */
data class AccountUsage(val account: Account, val usage: Usage?, val isDefault: Boolean = false)

/** GET /allowed-folders: where the app may start a conversation (those folders and everything in them). */
@Serializable
data class AllowedFolders(val folders: List<String> = emptyList(), val roots: Boolean = false)

/**
 * Is [path] one of [folders] or inside one? Only for a plain absolute path: one with ~, .. or a link is for the server
 * to tell (it resolves them), so it counts as allowed here.
 */
fun insideAllowed(path: String, folders: List<String>): Boolean {
    val p = path.trim().trimEnd('/')
    if (!p.startsWith("/") || "/../" in "$p/" || "/./" in "$p/") return true
    return folders.any { f -> val base = f.trimEnd('/'); base.isEmpty() || p == base || p.startsWith("$base/") }
}

@Serializable
data class LaunchOptions(val groups: List<LaunchGroup>, val default: List<String>)

@Serializable
data class NewConversation(
    val path: String,
    val name: String = "",
    val options: List<String>,
    val pr: String = "",
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("remote_control") val remoteControl: Boolean = false,
    @SerialName("auto_continue") val autoContinue: Boolean = true,
    val prompt: String = "",
    /** An own git worktree for the conversation (a new session or one from a pull request). */
    val worktree: Boolean = false,
    /** The Claude account it runs under ([Account.name]); null = the default one (and what an older ccc does). */
    val account: String? = null,
)

/** The installed Claude Code plugins and the ones the user has switched on. */
@Serializable
data class Plugins(val installed: List<String> = emptyList(), val enabled: List<String> = emptyList())

/** A Claude Code subagent of a folder: a whole conversation can run as one. */
@Serializable
data class AgentBrief(val name: String, val description: String = "", val problem: String = "")

@Serializable
data class Groups(val mode: String, val own: List<String> = emptyList())

@Serializable
data class SearchHit(
    @SerialName("conversation_id") val conversationId: Int,
    val name: String,
    val time: String? = null,
    val kind: String,
    val snippet: String,
)

@Serializable
data class Export(val filename: String, val markdown: String)

/** A conversation that needs you: kind is "approval", "error", "limit" or "done". */
@Serializable
data class Waiting(
    @SerialName("conversation_id") val conversationId: Int,
    val name: String,
    val kind: String,
    val label: String,
)

@Serializable
data class PromptPreset(
    val number: Int,
    val name: String,
    val text: String,
    @SerialName("send_now") val sendNow: Boolean = false,
)

/** A New conversation preset (or the last choice): options and the two switches. */
@Serializable
data class LaunchChoice(
    val options: List<String>,
    @SerialName("auto_continue") val autoContinue: Boolean = true,
    @SerialName("remote_control") val remoteControl: Boolean = false,
    val name: String? = null,
)

@Serializable
data class LaunchPresets(val last: LaunchChoice? = null, val presets: List<LaunchChoice> = emptyList())

/** A Claude Code session recorded in a folder (to resume). */
@Serializable
data class Session(
    @SerialName("session_id") val sessionId: String,
    val modified: String? = null,
    @SerialName("first_prompt") val firstPrompt: String = "",
    val messages: Int = 0,
)

@Serializable
data class Task(
    val id: Int,
    val text: String,
    @SerialName("not_before") val notBefore: String? = null,
    @SerialName("by_routine") val byRoutine: Boolean = false,
)

/** A conversation's task queue and its switches. */
@Serializable
data class Tasks(
    val paused: Boolean = false,
    @SerialName("auto_continue") val autoContinue: Boolean = true,
    /** May ccc move it to another account at a usage limit (ccc #416): true / false, null = as the settings say. */
    @SerialName("switch_account") val switchAccount: Boolean? = null,
    val tasks: List<Task> = emptyList(),
)

@Serializable
data class Change(
    val conversations: List<Int> = emptyList(),
    val removed: List<Int> = emptyList(),
    /** A new ccc version was found (or taken). */
    val update: Boolean = false,
    /** A workflow or one of its runs changed (Icenux/ccc_TUI#435). */
    val pipelines: Boolean = false,
)

/** What the events stream says. */
sealed interface ServerEvent {
    /** The stream is open: whatever happened while it wasn't, fetch it now. */
    data object Connected : ServerEvent

    data class Changed(val change: Change) : ServerEvent
}
