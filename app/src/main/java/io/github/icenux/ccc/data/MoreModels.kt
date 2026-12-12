package io.github.icenux.ccc.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Reviews, goals, workflows, routines, live sessions, analytics and settings (src/ccc/api_agents.py, api_views.py). */

/** The answer of POST /pair: the token of this phone's own device. */
@Serializable
data class PairResult(
    val token: String,
    @SerialName("device_id") val deviceId: Int,
    val name: String = "",
    val version: String = "",
)

/** A phone signed in to ccc's API (GET /devices); [current] is the one asking. */
@Serializable
data class Device(
    val id: Int,
    val name: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("last_ip") val lastIp: String = "",
    val current: Boolean = false,
    /** Set once the phone was signed out (only in the history, GET /devices?all=1): when, and how ("app", "computer", "token"). */
    @SerialName("revoked_at") val revokedAt: String? = null,
    @SerialName("revoked_by") val revokedBy: String? = null,
)

@Serializable
data class Devices(val devices: List<Device> = emptyList())

@Serializable
data class Review(
    val id: Int,
    val status: String,
    @SerialName("status_label") val statusLabel: String = "",
    val verdict: String? = null,
    val round: Int = 1,
    @SerialName("max_rounds") val maxRounds: Int = 1,
    @SerialName("until_pass") val untilPass: Boolean = false,
    val scope: String = "",
    val instructions: String = "",
    val report: String = "",
    val error: String = "",
    @SerialName("fix_sent") val fixSent: Boolean = false,
    @SerialName("can_apply") val canApply: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
)

@Serializable
data class Reviews(val active: Boolean = false, val reviews: List<Review> = emptyList())

@Serializable
data class Goal(
    val id: Int,
    val goal: String,
    @SerialName("check_command") val checkCommand: String = "",
    val round: Int = 1,
    @SerialName("max_rounds") val maxRounds: Int = 1,
    val status: String,
    @SerialName("status_label") val statusLabel: String = "",
    @SerialName("phase_label") val phaseLabel: String = "",
    @SerialName("last_reason") val lastReason: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    /** When the loop ended (still running, or an older ccc: null). */
    @SerialName("finished_at") val finishedAt: String? = null,
) {
    /** How long an ended loop ran, in seconds; null while it runs or when ccc didn't say when it began and ended. */
    val tookSeconds: Long? get() = Elapsed.between(createdAt, finishedAt)
}

@Serializable
data class Goals(val active: Boolean = false, val goals: List<Goal> = emptyList())

@Serializable
data class WorkflowTemplate(
    val name: String,
    val title: String,
    val steps: String = "",
    val details: String = "",
    @SerialName("max_rounds") val maxRounds: Int = 3,
)

/** state: "done", "now", "waits" or "to_come". */
@Serializable
data class WorkflowStep(val label: String, val state: String)

@Serializable
data class WorkflowEvent(
    val kind: String,
    @SerialName("kind_label") val kindLabel: String = "",
    val name: String = "",
    val round: Int = 1,
    val status: String = "",
    val verdict: String = "",
    val output: String = "",
)

@Serializable
data class WorkflowRun(
    val id: Int,
    val name: String,
    val task: String,
    val round: Int = 1,
    @SerialName("max_rounds") val maxRounds: Int = 1,
    val status: String,
    @SerialName("status_label") val statusLabel: String = "",
    @SerialName("last_reason") val lastReason: String = "",
    val steps: List<WorkflowStep> = emptyList(),
    val events: List<WorkflowEvent> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class Workflows(val active: Boolean = false, val waiting: Boolean = false, val runs: List<WorkflowRun> = emptyList())

@Serializable
data class RoutineKind(val kind: String, val label: String, val hint: String = "")

@Serializable
data class Routine(
    val id: Int,
    @SerialName("conversation_id") val conversationId: Int,
    val conversation: String = "",
    val name: String,
    val prompt: String,
    val kind: String,
    val value: String,
    val schedule: String = "",
    val fresh: Boolean = false,
    val enabled: Boolean = true,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_status") val lastStatus: String = "",
    val skipped: Int = 0,
)

@Serializable
data class Routines(val kinds: List<RoutineKind> = emptyList(), val routines: List<Routine> = emptyList())

@Serializable
data class RoutineRun(val status: String, val label: String)

@Serializable
data class LiveSession(
    @SerialName("session_id") val sessionId: String,
    val name: String,
    val cwd: String,
    val kind: String,
    val status: String? = null,
    val state: String? = null,
    /** kind / status / state in the phone's language (ccc translates them); absent from an older ccc. */
    @SerialName("kind_label") val kindLabel: String? = null,
    @SerialName("status_label") val statusLabel: String? = null,
    @SerialName("state_label") val stateLabel: String? = null,
)

@Serializable
data class DayTokens(val day: String, val tokens: Long)

@Serializable
data class ModelTokens(val model: String, val tokens: Long)

@Serializable
data class ConversationTokens(
    val id: Int,
    val name: String,
    val deleted: Boolean = false,
    val tokens: Long,
    val success: Int = 0,
    val errors: Int = 0,
    @SerialName("rate_limited") val rateLimited: Int = 0,
)

@Serializable
data class MonthTokens(val year: Int, val month: Int, val tokens: Long)

@Serializable
data class Analytics(
    val year: Int,
    val month: Int,
    val title: String,
    val total: Long,
    @SerialName("by_day") val byDay: List<DayTokens> = emptyList(),
    @SerialName("by_model") val byModel: List<ModelTokens> = emptyList(),
    @SerialName("by_conversation") val byConversation: List<ConversationTokens> = emptyList(),
    val months: List<MonthTokens> = emptyList(),
    @SerialName("blocked_minutes") val blockedMinutes: Double = 0.0,
    val reserve: Int? = null,
)

/** What a conversation's Claude Code shows: the screen with its colours (ANSI) and the cursor. */
@Serializable
data class Terminal(
    val screen: String,
    val width: Int = 80,
    val height: Int = 24,
    @SerialName("cursor_x") val cursorX: Int = 0,
    @SerialName("cursor_y") val cursorY: Int = 0,
    /** What scrolled off above the screen (only when asked for; empty in Claude Code's fullscreen mode). */
    val history: String = "",
)

@Serializable
data class Choice(val value: String, val label: String)

/** One kind of message Telegram / Discord can be told about (ccc.notify.CATEGORIES). */
@Serializable
data class NotifyCategory(val key: String, val label: String, val hint: String = "")

@Serializable
data class TelegramState(@SerialName("token_set") val tokenSet: Boolean = false, val chat: String = "", val on: Boolean = false)

@Serializable
data class DiscordState(val on: Boolean = false)

/** ccc's settings with the choices for each; secrets only as set / not set. */
@Serializable
data class CccSettings(
    val language: String,
    val languages: List<Choice> = emptyList(),
    val groups: String,
    @SerialName("groups_choices") val groupsChoices: List<Choice> = emptyList(),
    @SerialName("continue_text") val continueText: String = "",
    @SerialName("usage_reserve") val usageReserve: Int? = null,
    @SerialName("reserve_choices") val reserveChoices: List<Int> = emptyList(),
    @SerialName("review_model") val reviewModel: String = "",
    @SerialName("review_models") val reviewModels: List<Choice> = emptyList(),
    @SerialName("export_folder") val exportFolder: String = "",
    @SerialName("export_send") val exportSend: String = "",
    @SerialName("send_choices") val sendChoices: List<Choice> = emptyList(),
    @SerialName("archive_folder") val archiveFolder: String = "",
    val telegram: TelegramState = TelegramState(),
    val discord: DiscordState = DiscordState(),
    @SerialName("notify_categories") val notifyCategories: List<NotifyCategory> = emptyList(),
    @SerialName("notify_telegram") val notifyTelegram: Map<String, Boolean> = emptyMap(),
    @SerialName("notify_discord") val notifyDiscord: Map<String, Boolean> = emptyMap(),
    @SerialName("launch_presets") val launchPresets: List<String> = emptyList(),
    /** May ccc move conversations to another account at a usage limit (ccc #416; older ccc: null, not shown). */
    @SerialName("switch_at_limit") val switchAtLimit: Boolean? = null,
)

// --- Claude Code subagents (src/ccc/api_subagents.py): the files in .claude/agents ----------------------------

/**
 * One agent: [tools] null = every tool, [model] "" = the session's. [problem] says why Claude Code would skip the
 * file (empty = it loads), [overridden] that an agent of the same name closer to the project wins. [prompt] and
 * [version] come only with one agent (GET /agents/{scope}/{name}); [version] must go back with a change.
 */
@Serializable
data class Subagent(
    val name: String,
    val description: String = "",
    val scope: String = SCOPE_PROJECT,
    val tools: List<String>? = null,
    val model: String = "",
    val problem: String = "",
    val overridden: Boolean = false,
    val file: String = "",
    val prompt: String = "",
    val version: String = "",
    @SerialName("new_folder") val newFolder: Boolean = false,
) {
    companion object {
        const val SCOPE_PROJECT = "project"
        const val SCOPE_USER = "user"
        private val ADDRESSABLE = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")

        /**
         * Whether the app may put [name] into a request. The name comes from the agent's file, so anything can be
         * in it; only plain names (no slash, nothing that reads as a path) are used. Others are changed on the computer.
         */
        fun addressable(name: String): Boolean = ADDRESSABLE.matches(name)
    }
}

@Serializable
data class SubagentTemplate(
    val key: String,
    val title: String,
    val description: String,
    val tools: List<String> = emptyList(),
    val model: String = "",
    val prompt: String = "",
)

/** A wizard answer: "may it change anything?" ([tools]) or "how thorough?" ([model]). */
@Serializable
data class SubagentChoice(val key: String, val label: String, val tools: List<String> = emptyList(), val model: String = "")

/** What a new agent is offered (GET /agent-options), in the phone's language. */
@Serializable
data class SubagentOptions(
    val templates: List<SubagentTemplate> = emptyList(),
    val access: List<SubagentChoice> = emptyList(),
    val effort: List<SubagentChoice> = emptyList(),
    val models: List<String> = emptyList(),
    /** How each model reads ("claude-opus-5-5" → "Opus 5.5", Icenux/ccc_android#131); an older ccc sends none. */
    @SerialName("model_labels") val modelLabels: Map<String, String> = emptyMap(),
    @SerialName("default_access") val defaultAccess: String = "read",
    @SerialName("default_effort") val defaultEffort: String = "balanced",
)

/** The instructions of a new agent: [by] is "outline" or "claude". */
@Serializable
data class SubagentPrompt(val prompt: String, val by: String = "")

@Serializable
data class SubagentRemoved(val removed: String)


/** The device asking (GET /me, Icenux/ccc_TUI#364). */
@Serializable
data class MeDevice(val id: Int, val name: String = "")

/**
 * What this device may (GET /me, Icenux/ccc_TUI#364): the admin everything; a restricted device sees only the
 * conversations in its [folders] and those given to it, uses only its [accounts], starts conversations only with
 * [canCreate], and reaches none of ccc's own things (settings, workflows, routines, notes, analytics, live sessions,
 * agents). An older ccc has no /me: every device is the admin there.
 */
@Serializable
data class Me(
    val device: MeDevice? = null,
    val admin: Boolean = true,
    val folders: List<String> = emptyList(),
    val conversations: List<Int> = emptyList(),
    val accounts: List<String> = emptyList(),
    @SerialName("can_create") val canCreate: Boolean = true,
)
