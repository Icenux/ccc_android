package io.github.icenux.ccc.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.ApiException
import io.github.icenux.ccc.data.SavedServer
import io.github.icenux.ccc.data.AppRelease
import io.github.icenux.ccc.data.ReleaseApi
import io.github.icenux.ccc.data.Versions
import io.github.icenux.ccc.notify.ApkInstaller
import io.github.icenux.ccc.data.CccApi
import io.github.icenux.ccc.data.Change
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.Me
import io.github.icenux.ccc.data.ConversationDetail
import io.github.icenux.ccc.data.Device
import io.github.icenux.ccc.data.Export
import io.github.icenux.ccc.data.LaunchOptions
import io.github.icenux.ccc.data.LaunchPresets
import io.github.icenux.ccc.data.Message
import io.github.icenux.ccc.data.NewConversation
import io.github.icenux.ccc.data.Pairing
import io.github.icenux.ccc.data.PairingInvite
import io.github.icenux.ccc.data.Permission
import io.github.icenux.ccc.data.PlainHttpRefused
import io.github.icenux.ccc.data.PromptPreset
import io.github.icenux.ccc.data.SearchHit
import io.github.icenux.ccc.data.Session
import io.github.icenux.ccc.data.ServerEvent
import io.github.icenux.ccc.data.Settings
import io.github.icenux.ccc.data.Status
import io.github.icenux.ccc.data.Usage
import io.github.icenux.ccc.data.Waiting
import io.github.icenux.ccc.notify.WatchService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitAll

/** The app's screens; the last one of the stack is shown. */
sealed interface Screen {
    data object Setup : Screen
    /** Signing in to one more ccc (#80), over the app. */
    data object AddServer : Screen
    data object Conversations : Screen
    data class Conversation(val id: Int) : Screen
    /**
     * A conversation's overview: numbers and what waits for you (the Dashboard's rows open it); beside it its task
     * queue (t in ccc, #83) and what its subagents did (ccc #286, #86). [page] is the one shown (PAGE_…).
     */
    data class ConversationDetail(val id: Int, val page: Int = PAGE_CONVERSATION) : Screen
    /** One run of the conversation's subagents (ccc #286); all of them are a page of [ConversationDetail]. */
    data class SubagentRunDetail(val id: Int, val agentId: String) : Screen
    data object Approvals : Screen
    data object NewConversation : Screen
    /** A conversation's reviews, goals, workflows and questions; [tab] 0 … 3. */
    data class Agents(val id: Int, val tab: Int = 0) : Screen
    data object Routines : Screen
    /** ccc's workflows (Icenux/ccc_TUI#435); one of them with its runs; one run. */
    data object Pipelines : Screen
    data class Pipeline(val name: String) : Screen
    data class PipelineRun(val id: Int) : Screen
    /** The Claude Code agents: the files in .claude/agents. (Not [Agents]: those are a conversation's reviews, goals and workflows.) */
    data object Subagents : Screen
    /** ccc's own Markdown notes, shared with the computer (ccc #223). */
    data object Notes : Screen
    /** The notes' archive (ccc's archived-notes/). */
    data object NotesArchive : Screen
    data object Analytics : Screen
    data object CccSettings : Screen
    /** A conversation's Claude Code, live. */
    data class Terminal(val id: Int) : Screen
}

/** Updating this app from its newest GitHub release: [phase] while it downloads. */
data class AppUpdateState(val phase: Phase = Phase.IDLE, val progress: Float = 0f) {
    enum class Phase { IDLE, DOWNLOADING }

    val busy: Boolean get() = phase != Phase.IDLE
}

/** How often the open chat reads the terminal for a question of Claude Code. */
private const val PROMPT_POLL_MS = 2_000L
private const val SUBAGENTS_POLL_MS = 3_000L

/** While only events of the stream refresh the list: how often the status and the usage limits are read again anyway. */
private const val STATUS_EVERY_MS = 30_000L
private const val USAGE_EVERY_MS = 60_000L
/** How often, and how many times, the status is read while ccc installs an update (ten minutes in all). */
private const val INSTALL_LOOK_MS = 5_000L
private const val INSTALL_LOOKS = 120

/** How often the app looks for a new release when it comes to the foreground. */
private const val RELEASE_CHECK_MS = 6 * 60 * 60 * 1000L

/** The tabs of the main screen: the bottom bar's Dashboard / Chats / Tasks, and Archive and Live sessions from the side menu. */
enum class HomeTab { DASHBOARD, CONVERSATIONS, TASKS, ARCHIVE, SESSIONS }

/** One waiting task of the all-conversations queue. */
data class QueueEntry(
    val conversationId: Int,
    val conversation: String,
    val task: io.github.icenux.ccc.data.Task,
    /** 0-based place in its own conversation's queue. */
    val position: Int,
    val paused: Boolean,
)

private data class Seven<A, B, C, D, E, F, G>(
    val a: A, val b: B, val c: C, val d: D, val e: E, val f: F, val g: G,
)

private data class Four<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

data class HomeState(
    val status: Status? = null,
    val conversations: List<Conversation> = emptyList(),
    val permissions: List<Permission> = emptyList(),
    val usage: Usage? = null,
    val archived: List<Conversation> = emptyList(),
    /** The tab of the main screen. */
    val tab: HomeTab = HomeTab.DASHBOARD,
    /** The search field as typed: words matched against name and folder (see ListFilter). */
    val filter: String = "",
    /** The states picked in the filter menu (ListFilter's markers); empty = all. */
    val filterStates: Set<Char> = emptySet(),
    /** Conversations that need you, most urgent first. */
    val waiting: List<Waiting> = emptyList(),
    val ownGroups: List<String> = emptyList(),
    val promptPresets: List<PromptPreset> = emptyList(),
    /** Every conversation's waiting tasks (null until loaded): the Tasks tab. */
    val queue: List<QueueEntry>? = null,
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The events stream is open: what the app shows is current. */
    val live: Boolean = false,
    /** ccc hasn't answered for a while and nothing was loaded: the screen offers to try again or connect elsewhere (#72). */
    val unreachable: Boolean = false,
    /** What this device may (Icenux/ccc_TUI#364): a restricted one is shown only what it can use. */
    val me: Me = Me(),
    /** The questions Claude Code asks in its terminals now (#130: in the bell). */
    val questions: List<io.github.icenux.ccc.data.Alert.Question> = emptyList(),
) {
    val showArchive: Boolean get() = tab == HomeTab.ARCHIVE
}

data class ConversationState(
    val id: Int,
    val detail: ConversationDetail? = null,
    /** Oldest first. */
    val messages: List<Message> = emptyList(),
    val loadingOlder: Boolean = false,
    val sending: Boolean = false,
    /** Files for the @-mention being typed. */
    val mentions: List<String> = emptyList(),
    /** The slash commands it can use, loaded when "/" is first typed (#132); null: not loaded yet. */
    val commands: io.github.icenux.ccc.data.SlashCommandList? = null,
    /** A question Claude Code asks in its terminal (not an approval of ccc's), read from the screen. */
    val prompt: io.github.icenux.ccc.data.TerminalPrompt? = null,
    /** The quick look at the tokens (its account's limits, the context), loaded when opened; null: not opened. */
    val peek: UsagePeek? = null,
) {
    val hasOlder: Boolean get() = (messages.firstOrNull()?.index ?: 0) > 0
}

/** The usage window of a conversation: its account's limits as Anthropic reports them and its context fill. */
data class UsagePeek(
    val loading: Boolean = true,
    /** null when not loaded or unknown. */
    val usage: io.github.icenux.ccc.data.Usage? = null,
    /** Whether the account's Claude Code reports the context to ccc (unknown / older ccc: null). */
    val statusline: Boolean? = null,
    val connecting: Boolean = false,
)

data class NewConversationState(
    val options: LaunchOptions? = null,
    val projects: List<String> = emptyList(),
    /** The Claude accounts to start it under; null: an older ccc without them. */
    val accounts: io.github.icenux.ccc.data.Accounts? = null,
    /** Where it may be started (ccc api roots); null: an older ccc that doesn't say (it still refuses with a 403). */
    val allowed: io.github.icenux.ccc.data.AllowedFolders? = null,
    /** The account it will run under; null = the server's default. Sessions, MCP servers, plugins and agents are its own. */
    val account: String? = null,
    val presets: LaunchPresets? = null,
    /** Sessions of [sessionsFor] (to resume one). */
    val sessions: List<Session> = emptyList(),
    val sessionsFor: String = "",
    /** Names of the MCP servers configured in [mcpFor] (to pick from). */
    val mcpServers: List<String> = emptyList(),
    val mcpFor: String = "",
    /** The installed Claude Code plugins (to pick from). */
    val plugins: io.github.icenux.ccc.data.Plugins = io.github.icenux.ccc.data.Plugins(),
    /** The subagents of [agentsFor] (one can run the whole conversation). */
    val agents: List<io.github.icenux.ccc.data.AgentBrief> = emptyList(),
    val agentsFor: String = "",
    /** The server's refusal ("allow it on the computer: ccc api roots --add …") for [deniedFor], else empty. */
    val folderDenied: String = "",
    val deniedFor: String = "",
    val creating: Boolean = false,
    /** Why the server refused to start it (stays in the sheet, where a snackbar is easily missed); empty: nothing wrong. */
    val error: String = "",
) {
    /** What a list ([sessionsFor], [mcpFor], [agentsFor]) is for: the folder and the account. */
    fun loadedFor(path: String) = path + "\u0000" + (account ?: "\u0001default")  // null (server's default) is not ""
}

/** The task queue of conversation [id]. */
data class TasksState(val id: Int, val tasks: io.github.icenux.ccc.data.Tasks? = null)

/** The overview of conversation [id] (null until loaded, or when this ccc does not know it). */
data class OverviewState(
    val id: Int,
    val overview: io.github.icenux.ccc.data.Overview? = null,
    /** The subagent runs for the detail's section (null: none yet, or an older ccc). */
    val subagents: io.github.icenux.ccc.data.SubagentRuns? = null,
)

/** The subagent runs of conversation [id]; [run] is the opened one ([runId]) with its prompt, steps and result. */
data class RunsState(
    val id: Int,
    val runs: io.github.icenux.ccc.data.SubagentRuns? = null,
    val failed: Boolean = false,
    val runId: String = "",
    val run: io.github.icenux.ccc.data.SubagentRun? = null,
)

/**
 * [shown] with [fresh] — the server's answer to "what follows the last one shown" — after it; each message once,
 * whatever of [fresh] is shown already. Null when they don't join: [fresh] starts later than right after [shown]
 * (the server returns only the newest ones), so appending would leave a hole.
 */
internal fun appendNewer(shown: List<Message>, fresh: List<Message>): List<Message>? {
    val last = shown.lastOrNull()?.index ?: return fresh
    val first = fresh.firstOrNull()?.index ?: return shown
    if (first > last + 1) return null
    return shown + fresh.filter { it.index > last }
}

/** [older] in front of [shown]: only the ones before its first, so none is there twice. */
internal fun prependOlder(shown: List<Message>, older: List<Message>): List<Message> {
    val first = shown.firstOrNull()?.index ?: return shown
    return older.filter { it.index < first } + shown
}

/** The stack without the new-conversation sheet, wherever it is; the screen at the bottom always stays. */
internal fun withoutNewConversation(stack: List<Screen>): List<Screen> =
    stack.filterIndexed { i, screen -> i == 0 || screen != Screen.NewConversation }

/**
 * Claude Code runs in a terminal ccc can type into (an interactive or a remote-control conversation): it has the
 * terminal screen, "send now", and questions asked on that screen.
 */
internal fun hasTerminal(deliveryMode: String?): Boolean = deliveryMode == "interactive" || deliveryMode == "remote_control"

data class SearchState(val query: String = "", val hits: List<SearchHit> = emptyList(), val searching: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = Settings(application)
    // A saved address CccApi no longer takes (plain http outside a private network, kept by an older build) must
    // not take the app down at its start: it opens signed out, the address is asked again.
    private var api: CccApi? = settings.takeIf { it.configured }?.let { runCatching { api(it.server, it.token) }.getOrNull() }

    private val _screens = MutableStateFlow(listOf(if (api != null) Screen.Conversations else Screen.Setup))
    val screens: StateFlow<List<Screen>> = _screens.asStateFlow()

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    private val reachability = io.github.icenux.ccc.data.Reachability()

    /** A failed attempt to reach ccc; before anything was loaded, enough of them show the choice (#72). */
    private fun serverFailed() {
        if (_home.value.loaded) return  // the list is there: the "offline" mark is enough
        if (reachability.failed()) _home.update { it.copy(unreachable = true) }
    }

    /** ccc answered. */
    private fun serverReached() {
        reachability.reached()
        _home.update { if (it.unreachable) it.copy(unreachable = false) else it }
    }

    /** "Try again" of the unreachable screen: count from zero and look once more. */
    fun retryServer() {
        serverReached()
        restartEvents()
        viewModelScope.launch { refresh() }
    }

    /** "Connect to another computer": the connection screen over the list; the old pairing stays until a new one works. */
    fun changeServer() = open(Screen.Setup)

    private val _conversation = MutableStateFlow<ConversationState?>(null)
    val conversation: StateFlow<ConversationState?> = _conversation.asStateFlow()

    private val _newConversation = MutableStateFlow(NewConversationState())
    val newConversation: StateFlow<NewConversationState> = _newConversation.asStateFlow()

    private val _tasks = MutableStateFlow<TasksState?>(null)
    val tasks: StateFlow<TasksState?> = _tasks.asStateFlow()

    /** The Claude accounts an open conversation can move to (ccc #416); null: not loaded, or an older ccc. */
    private val _accounts = MutableStateFlow<io.github.icenux.ccc.data.Accounts?>(null)
    val accounts: StateFlow<io.github.icenux.ccc.data.Accounts?> = _accounts.asStateFlow()

    private val _overview = MutableStateFlow<OverviewState?>(null)
    val overview: StateFlow<OverviewState?> = _overview.asStateFlow()

    private val _subagents = MutableStateFlow<RunsState?>(null)
    val subagents: StateFlow<RunsState?> = _subagents.asStateFlow()
    private var subagentsPoll: Job? = null

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    /** A conversation to share (Markdown); handed to the share sheet once, then [shared]. */
    private val _share = MutableStateFlow<Export?>(null)
    val share: StateFlow<Export?> = _share.asStateFlow()

    /** A message for a snackbar; shown once, then [messageShown]. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** The server this phone is signed in to now (empty when none): a QR code for another one is flagged. */
    val server: String get() = settings.server

    /** The app's own language ("" = the phone's): a change takes effect when the screen is recreated. */
    val language: String get() = settings.language
    fun setLanguage(tag: String) {
        settings.language = tag
        io.github.icenux.ccc.data.Language.apply(getApplication())
    }

    private val _notifications = MutableStateFlow(settings.notifications)
    /** Notifications while the app is closed (notify.WatchService). */
    val notifications: StateFlow<Boolean> = _notifications.asStateFlow()

    fun setNotifications(on: Boolean) {
        settings.notifications = on
        _notifications.value = on
        WatchService.sync(getApplication())
    }

    private val _alertKinds = MutableStateFlow(settings.alertKinds)
    /** Which kinds of notification to get (AlertKind keys). */
    val alertKinds: StateFlow<Set<String>> = _alertKinds.asStateFlow()

    fun setAlertKinds(kinds: Set<String>) {
        settings.alertKinds = kinds
        _alertKinds.value = kinds
    }

    private val _persistent = MutableStateFlow(settings.persistent)
    /** The lasting notification with usage and conversation counts. */
    val persistent: StateFlow<Boolean> = _persistent.asStateFlow()

    fun setPersistent(on: Boolean) {
        settings.persistent = on
        _persistent.value = on
        WatchService.sync(getApplication())
    }

    /** Asked once after sign-in (the system dialog); false again after sign-out. */
    var notificationsAsked: Boolean
        get() = settings.notificationsAsked
        set(value) { settings.notificationsAsked = value }

    private val _listDetails = MutableStateFlow(settings.listDetails)
    /** What a conversation's row shows (data.ListDetail), kept on the phone. */
    val listDetails: StateFlow<Set<String>> = _listDetails.asStateFlow()

    fun setListDetail(key: String, on: Boolean) {
        val next = if (on) _listDetails.value + key else _listDetails.value - key
        settings.listDetails = next
        _listDetails.value = next
    }

    /** The version this app has (its versionName; "0.0.0-dev" for a build made by hand). */
    private val appVersion: String = runCatching {
        val app = getApplication<Application>()
        app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    private val releases = ReleaseApi()
    private var releaseChecked = 0L

    /** A release newer than this app, or null. */
    private val _newVersion = MutableStateFlow<AppRelease?>(null)
    val newVersion: StateFlow<AppRelease?> = _newVersion.asStateFlow()

    /** Look for a newer release on GitHub (at most every few hours unless [force]). */
    fun checkNewVersion(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - releaseChecked < RELEASE_CHECK_MS) return
        if (Versions.parse(appVersion) == null) return
        releaseChecked = now
        viewModelScope.launch {
            var latest: AppRelease? = null
            if (apiFailure { latest = releases.latest() } != null) releaseChecked = 0  // not looked: look again next time
            _newVersion.value = latest?.takeIf { Versions.isNewer(it.version, appVersion) }
        }
    }

    /** The result of the last "Update now": shown in a dialog (a snackbar is easy to miss), whatever it was. */
    data class UpdateOutcome(val ok: Boolean, val text: String, val restart: Boolean = false)

    private val _updateOutcome = MutableStateFlow<UpdateOutcome?>(null)
    val updateOutcome: StateFlow<UpdateOutcome?> = _updateOutcome.asStateFlow()

    fun updateOutcomeShown() {
        _updateOutcome.value = null
    }

    /** Update ccc (it pulls, installs, restarts); success and the reason of a failure both go to [updateOutcome]. */
    fun applyUpdate() = changeCcc(restart = false, R.string.update_done) { it.applyUpdate() }

    /** Restart ccc's services after an upgrade of the package (only while no task runs); the outcome goes to [updateOutcome]. */
    fun restartCcc() = changeCcc(restart = true, R.string.restart_done) { it.restart() }

    /** [call] updates or restarts ccc; [done] is said when ccc itself says nothing. The list is read again once ccc is back. */
    private fun changeCcc(restart: Boolean, done: Int, call: suspend (CccApi) -> io.github.icenux.ccc.data.UpdateResult) {
        viewModelScope.launch {
            val client = api ?: return@launch
            var said = ""
            val failure = apiFailure { said = call(client).message }
            _updateOutcome.value =
                if (failure == null) UpdateOutcome(true, said.ifBlank { text(done) }, restart)
                else UpdateOutcome(false, describe(failure), restart)
            delay(3_000)
            refresh()
            followInstall(client)
        }
    }

    /**
     * While ccc installs an update the banner says so, and no event tells how it ended when it failed (ccc doesn't
     * restart then): the status is looked at until it says. Quietly — once ccc restarts it can't be reached, and
     * the events stream reads everything anew when it is back.
     */
    private suspend fun followInstall(client: CccApi) {
        var looks = 0
        while (api === client && _home.value.status?.update?.installing != null && looks++ < INSTALL_LOOKS) {
            delay(INSTALL_LOOK_MS)
            val status = optional { client.status() } ?: return
            if (api === client) _home.update { it.copy(status = status) }
        }
    }

    private val _appUpdate = MutableStateFlow(AppUpdateState())
    val appUpdate: StateFlow<AppUpdateState> = _appUpdate.asStateFlow()

    /** The downloaded app, to be handed to the installer (the activity does it, then calls [installStarted]). */
    private val _install = MutableStateFlow<java.io.File?>(null)
    val install: StateFlow<java.io.File?> = _install.asStateFlow()

    fun installStarted() {
        _install.value = null
    }

    /** The downloaded app waiting for the person to allow "install unknown apps" in the system settings. */
    private var waitingForInstallPermission: java.io.File? = null

    fun installWaitsForPermission(apk: java.io.File) {
        waitingForInstallPermission = apk
    }

    /** The person is back from the settings: install if allowed, otherwise tell it (the download is dropped). */
    fun installPermissionChecked(allowed: Boolean, notAllowedText: String) {
        val apk = waitingForInstallPermission ?: return
        waitingForInstallPermission = null
        if (allowed) _install.value = apk else _message.value = notAllowedText
    }

    /** Download the new version; the activity then installs it. */
    fun updateApp() {
        val release = _newVersion.value ?: return
        if (_appUpdate.value.busy) return
        viewModelScope.launch {
            try {
                // Not guard {}: a download from GitHub that failed says nothing about whether ccc can be reached.
                apiFailure {
                    _appUpdate.value = AppUpdateState(AppUpdateState.Phase.DOWNLOADING)
                    val file = java.io.File(getApplication<Application>().cacheDir, "app-update/ccc.apk")
                    releases.download(release.apkUrl, file) { _appUpdate.value = AppUpdateState(AppUpdateState.Phase.DOWNLOADING, it) }
                    _install.value = file
                }?.let { _message.value = describe(it) }
            } finally {
                _appUpdate.value = AppUpdateState()
            }
        }
    }

    init {
        viewModelScope.launch { ApkInstaller.problem.collect { text -> text?.let { _message.value = it; ApkInstaller.problem.value = null } } }
    }

    private var events: Job? = null
    private var foreground = false
    private val _effects = MutableStateFlow(settings.effects)
    /** Glow and endless animations (the side menu's switch). */
    val effects: StateFlow<Boolean> = _effects.asStateFlow()

    fun setEffects(value: Boolean) {
        settings.effects = value
        _effects.value = value
    }

    private val _swipeTabs = MutableStateFlow(settings.swipeTabs)
    /** Whether a swipe goes between the places of the bottom bar (a setting on the General tab, #81). */
    val swipeTabs: StateFlow<Boolean> = _swipeTabs.asStateFlow()

    fun setSwipeTabs(value: Boolean) {
        settings.swipeTabs = value
        _swipeTabs.value = value
    }

    private val _enterSends = MutableStateFlow(settings.enterSends)
    /** Whether Enter sends the message in the chat (a setting on the General tab). */
    val enterSends: StateFlow<Boolean> = _enterSends.asStateFlow()

    fun setEnterSends(value: Boolean) {
        settings.enterSends = value
        _enterSends.value = value
    }

    /** Agents, routines, live sessions, analytics, ccc's settings. */
    /** Half-written prompts, shared by the conversation and its terminal. */
    val drafts = DraftStore()

    val more = MoreModel(viewModelScope, { block -> guard { api?.let { block(it) } } }, { _message.value = it })

    private var searching: Job? = null
    private var mentioning: Job? = null

    // --- navigation --------------------------------------------------------------

    fun open(screen: Screen) {
        _screens.update { it + screen }
        when (screen) {
            is Screen.Conversation -> openConversation(screen.id)
            Screen.NewConversation -> loadLaunchOptions()
            is Screen.ConversationDetail -> openDetail(screen.id)
            is Screen.SubagentRunDetail -> openSubagents(screen.id, screen.agentId)
            is Screen.Agents -> more.openAgents(screen.id)
            Screen.Routines -> more.loadRoutines()
            Screen.Pipelines -> more.loadPipelines()
            is Screen.Pipeline -> more.openPipeline(screen.name)
            is Screen.PipelineRun -> more.openPipelineRun(screen.id)
            Screen.Subagents -> more.openSubagents()
            Screen.Notes -> { more.closeNote(); more.openNotes() }
            Screen.NotesArchive -> { more.closeNote(); more.openNotes(archived = true) }
            Screen.Analytics -> { more.loadAnalytics(); more.loadAccountUsage() }
            // A restricted device may not read ccc's settings (#364): its screen has the app's own only.
            Screen.CccSettings -> { more.clearSettings(); if (_home.value.me.admin) more.loadSettings() }
            is Screen.Terminal -> more.openTerminal(screen.id, { api }, { foreground && _screens.value.lastOrNull() == screen })
            else -> Unit
        }
    }

    /** A bottom-bar tab or a side-menu entry: back to the main screen, on [tab]. */
    fun goTo(tab: HomeTab) {
        _screens.value = listOf(Screen.Conversations)
        _conversation.value = null
        more.closeTerminal()
        more.closeAgents()
        showTab(tab)
    }

    /** A side-menu entry that is a screen of its own, directly on top of the main screen. */
    fun goTo(screen: Screen) {
        _screens.value = listOf(Screen.Conversations)
        _conversation.value = null
        more.closeTerminal()
        more.closeAgents()
        open(screen)
    }

    /** A notification tapped: its conversation on top of the list. */
    fun openFromNotification(id: Int) {
        if (api == null) return
        _screens.value = listOf(Screen.Conversations)
        // Whatever was open is left: its terminal is not read on, its agents are not reloaded with every event.
        more.closeTerminal()
        more.closeAgents()
        open(Screen.Conversation(id))
    }

    fun back() {
        _screens.update { if (it.size > 1) it.dropLast(1) else it }
        val current = _screens.value.last()
        if (_screens.value.none { it is Screen.Terminal }) more.closeTerminal()
        // The agents screen left: its conversation's reviews, goals and workflows are no longer reloaded with every event.
        if (_screens.value.none { it is Screen.Agents }) more.closeAgents()
        // Back on the agents of another conversation than the one loaded last.
        else if (current is Screen.Agents && more.agents.value?.id != current.id) more.openAgents(current.id)
        _conversation.update { state -> state?.takeIf { current is Screen.Conversation && current.id == it.id } }
        if (current is Screen.Conversation && _conversation.value == null) openConversation(current.id)
        // Back on another conversation's overview than the one loaded last (one opened from its chat, say).
        if (current is Screen.ConversationDetail) {
            if (_overview.value?.id != current.id || _tasks.value?.id != current.id) openDetail(current.id)
            else openSubagents(current.id, "")
        }
        // Back from a subagent's run on the run that started it: that one is the opened run again (the state still
        // named the nested one, so its parent's screen waited for ever).
        if (current is Screen.SubagentRunDetail) {
            _subagents.value.let { if (it?.id != current.id || it.runId != current.agentId) openSubagents(current.id, current.agentId) }
        }
    }

    /** The overview's page shown now (a swipe or a tab): back on the overview it is the same one. */
    fun detailPage(page: Int) {
        _screens.update { stack ->
            val top = stack.lastOrNull()
            if (top is Screen.ConversationDetail && top.page != page) stack.dropLast(1) + top.copy(page = page) else stack
        }
    }

    /** A conversation's overview and, on its second page, its task queue. */
    private fun openDetail(id: Int) {
        _overview.value = OverviewState(id)
        _tasks.value = TasksState(id)
        action { reloadOverview(id) }
        action { reloadTasks(id) }
        action { client -> _accounts.value = optional { client.accounts() } }
        openSubagents(id, "")
    }

    fun messageShown() {
        _message.value = null
    }

    // --- signing in -----------------------------------------------------------------

    /** Try the server and token; keep them when ccc answers. */
    fun connect(server: String, token: String, onDone: (Boolean) -> Unit) {
        val candidate = runCatching { CccApi(server, token) }.getOrElse {
            _message.value = addressProblem(it)
            onDone(false)
            return
        }
        viewModelScope.launch {
            val failure = apiFailure {
                candidate.status()
                signedIn(server, token)
            }
            // A typed token that ccc doesn't know is not "signed out on the computer". (Something that answers there
            // but is no ccc this app can read: not signed in either, and said so.)
            if (failure != null) {
                _message.value =
                    if (failure is ApiException && failure.code == 401 && failure.fromCcc) text(R.string.error_token_wrong)
                    else describe(failure)
            }
            onDone(failure == null)
        }
    }

    /** ccc at [server] took [token]: they are kept and everything goes there from now on. */
    private suspend fun signedIn(server: String, token: String) {
        // A new token replaces the old one on this phone: sign the old device out on ccc, so it
        // doesn't stay in the list as a phone nobody uses (not when it is the same token).
        // Only on the same ccc: a QR or token for another server must not reach out to the old one.
        val sameServer = Pairing.origin(settings.server) == Pairing.origin(server)
        val previous = api.takeIf { settings.token != token && sameServer }
        settings.save(server, token)
        _servers.value = settings.servers
        previous?.let { signOutOwnDevice(it) }
        use(server, token)
    }

    /** Why [CccApi] took no address: one that is none, or plain http to where it may not go. */
    private fun addressProblem(e: Throwable): String =
        text(if (e is PlainHttpRefused) R.string.error_server_http else R.string.error_server_address)

    private val _servers = MutableStateFlow(settings.servers)
    /** Every ccc this phone is signed in to (#80); [server] is the one in use. */
    val servers: StateFlow<List<SavedServer>> = _servers.asStateFlow()

    /** Go over to another ccc this phone is signed in to: its lists, its events, its notifications. */
    fun switchServer(target: SavedServer) {
        if (target.sameAs(settings.server) && target.token == settings.token) return
        settings.save(target.server, target.token)
        _servers.value = settings.servers
        use(target.server, target.token)
    }

    /** Add another ccc: the sign-in screen over the app, with a way back to the ccc in use. */
    fun addServer() {
        _invite.value = null
        open(Screen.AddServer)
    }

    /** Forget a ccc that isn't in use; it is signed out there too, as far as it answers. */
    fun forgetServer(target: SavedServer) {
        if (target.sameAs(settings.server)) return
        settings.forget(target.server)
        _servers.value = settings.servers
        runCatching { CccApi(target.server, target.token) }.getOrNull()?.let { old ->
            viewModelScope.launch { signOutOwnDevice(old) }
        }
    }

    /** From now on everything goes to [server]: nothing of the ccc before stays on the screen. */
    private fun use(server: String, token: String) {
        api = api(server, token)
        reachability.reached()
        _home.value = HomeState()
        _conversation.value = null
        _tasks.value = null
        _overview.value = null
        _subagents.value = null
        _search.value = SearchState()
        _devices.value = null
        forgetWritten()
        more.forgetServer()
        _screens.value = listOf(Screen.Conversations)
        restartEvents()
        viewModelScope.launch { refresh() }
        WatchService.restart(getApplication())
    }

    /**
     * What was being written for the ccc before: drafts are kept by the conversation's number, and #3 there is
     * another conversation than #3 here; the new conversation's lists and choices were that computer's.
     */
    private fun forgetWritten() {
        drafts.clear()
        _newConversation.value = NewConversationState()
    }

    /** Sign this phone's own (now replaced) device out with the token it had; a failure changes nothing. */
    private suspend fun signOutOwnDevice(old: CccApi) {
        // The old token no longer works, ccc is unreachable or its answer cannot be read: nothing to sign out, or no way to.
        apiFailure { old.devices().firstOrNull { it.current }?.let { old.removeDevice(it.id) } }
    }

    private val _invite = MutableStateFlow<PairingInvite?>(null)
    /** A scanned ccc QR code waiting for a yes: its host is shown first, since anyone can print one. */
    val invite: StateFlow<PairingInvite?> = _invite.asStateFlow()

    fun scanned(text: String) {
        val invite = Pairing.parse(text)
        if (invite == null) _message.value = text(R.string.error_qr) else _invite.value = invite
    }

    fun inviteDismissed() {
        _invite.value = null
    }

    /** The yes to [invite]: it becomes a signed-in phone. */
    fun pair(onDone: (Boolean) -> Unit) {
        val invite = _invite.value ?: return
        _invite.value = null
        val unpaired = runCatching { CccApi(invite.server) }.getOrElse {
            _message.value = addressProblem(it)
            onDone(false)
            return
        }
        viewModelScope.launch {
            var token = ""
            val failure = apiFailure { token = unpaired.pair(invite.code, deviceName()).token }
            if (failure == null) {
                // Kept at once, with no other call in between: the code is spent and ccc has this phone in its
                // list, so a connection lost right now must not throw the token away (the list then shows offline).
                signedIn(invite.server, token)
                onDone(true)
            } else {
                _message.value =
                    if (failure is ApiException && failure.code == 401 && failure.fromCcc) text(R.string.error_pairing)
                    else describe(failure)
                onDone(false)
            }
        }
    }

    /**
     * What this phone is called in ccc's device list: the name the owner gave it (Settings → About phone →
     * Device name, e.g. "Redmi Note 13 5G"), else the model code ("2312DRAABG") with the maker's name.
     */
    private fun deviceName(): String {
        val given = runCatching {
            android.provider.Settings.Global.getString(getApplication<Application>().contentResolver, "device_name")
        }.getOrNull()?.trim().orEmpty()
        if (given.isNotEmpty()) return given
        val model = Build.MODEL.orEmpty().trim()
        val maker = Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.uppercase() }
        return when {
            model.isEmpty() -> "Android"
            maker.isEmpty() || model.startsWith(maker, ignoreCase = true) -> model
            else -> "$maker $model"
        }
    }

    private val _devices = MutableStateFlow<List<Device>?>(null)
    /**
     * This phone as ccc knows it (null until loaded), for the connection card. The other devices are no business
     * of the app (#110): they are listed and signed out on the computer; an older ccc that still lists them all
     * is read for this one only.
     */
    val devices: StateFlow<List<Device>?> = _devices.asStateFlow()

    fun loadDevices() {
        val api = api ?: return
        viewModelScope.launch {
            guard { _devices.value = api.devices().filter { it.current } }
        }
    }

    fun signOut() {
        settings.clear()
        _servers.value = settings.servers
        // Signed in to another ccc too: go over to it instead of the sign-in screen (#80).
        settings.servers.firstOrNull()?.let { next ->
            settings.save(next.server, next.token)
            _notifications.value = false
            use(next.server, next.token)
            return
        }
        api = null
        events?.cancel()
        screenChanges.cancel()
        listChanges.cancel()
        reachability.reached()
        _home.value = HomeState()
        _conversation.value = null
        _tasks.value = null
        _overview.value = null
        _subagents.value = null
        _search.value = SearchState()
        _devices.value = null
        forgetWritten()
        more.forgetServer()
        _screens.value = listOf(Screen.Setup)
        _notifications.value = false
        WatchService.sync(getApplication())
    }

    // --- the app in front / behind ----------------------------------------------------

    /** Keep the events stream open only while the app is seen. */
    fun setForeground(value: Boolean) {
        if (value) checkNewVersion()
        foreground = value
        // ccc's settings are changed on the computer too (the TUI): look again when the app comes back (#174).
        if (value && _screens.value.lastOrNull() == Screen.CccSettings) more.loadSettings()
        if (value) restartEvents() else events?.cancel()
    }

    private fun restartEvents() {
        events?.cancel()
        // Whatever of the stream before still waits: the new stream starts with everything read anew.
        screenChanges.cancel()
        listChanges.cancel()
        val client = api ?: return
        if (!foreground) return
        events = viewModelScope.launch {
            var wait = 1_000L
            while (true) {
                val failure = apiFailure {
                    client.events().collect { event ->
                        when (event) {
                            ServerEvent.Connected -> {
                                serverReached()
                                wait = 1_000L
                                _home.update { it.copy(live = true) }
                                refresh()
                                _conversation.value?.let { reloadConversation(it.id) }
                            }
                            is ServerEvent.Changed -> onChange(event.change)
                        }
                    }
                }
                // Only ccc's own refusal ends the stream for good; a 401 of a proxy or a captive portal
                // standing in its place (#37) is a ccc that can't be reached now.
                if (failure is ApiException && failure.code == 401 && failure.fromCcc) {
                    _home.update { it.copy(live = false) }
                    _message.value = describe(failure)
                    return@launch
                }
                // ccc's own answer, even an error, means it is there. (An unreadable event is no reason to give the
                // stream up either: connect again and reload.)
                if (failure != null && unreached(failure)) serverFailed()
                // Closed or broken: connect again, waiting longer each time.
                _home.update { it.copy(live = false) }
                delay(wait)
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
    }

    /**
     * A change told by the events stream. While Claude writes there is one every second, so both halves take them
     * one at a time and merge what comes meanwhile (see [Conflated]); what is on screen does not wait for the list.
     */
    private fun onChange(change: Change) {
        screenChanges.offer(change)
        listChanges.offer(change)
    }

    private val screenChanges = Conflated(viewModelScope, ::mergeChanges, ::showChange)
    private val listChanges = Conflated(viewModelScope, ::mergeChanges, ::refreshFor)

    /** What is open of the changed conversations: its chat, its queue, its overview, its agents. */
    private suspend fun showChange(change: Change) {
        val open = _conversation.value?.id
        if (open != null && open in change.removed) {
            _screens.update { stack -> stack.filterNot { it is Screen.Conversation && it.id == open } }
            _conversation.value = null
        } else if (open != null && open in change.conversations) {
            reloadConversation(open)
        }
        _tasks.value?.id?.takeIf { it in change.conversations }?.let { reloadTasks(it) }
        _overview.value?.id?.takeIf { it in change.conversations }?.let { reloadOverview(it) }
        more.agents.value?.id?.takeIf { it in change.conversations }?.let { more.reloadAgents(it) }
        if (change.pipelines && _screens.value.any { it is Screen.Pipelines || it is Screen.Pipeline || it is Screen.PipelineRun }) {
            more.pipelinesChanged()
        }
    }

    // --- the list ----------------------------------------------------------------------

    fun pullToRefresh() {
        viewModelScope.launch {
            _home.update { it.copy(refreshing = true) }
            // What the tab shows besides the lists refresh() reads: without these a pull changed nothing there.
            when (_home.value.tab) {
                HomeTab.SESSIONS -> more.loadSessions()
                HomeTab.TASKS -> if (_home.value.me.admin) more.loadRoutines()  // the queue itself is loaded by refresh()
                else -> Unit
            }
            refresh()
            _home.update { it.copy(refreshing = false) }
        }
    }

    private suspend fun refresh() {
        val client = api ?: return
        guard {
            // All at once: one after another a refresh took the sum of seven round trips, so the list
            // changed a second after a tap (archive, delete group). Usage comes from Anthropic through
            // ccc — slower, and not worth an error or a wait.
            val (status, conversations, permissions, archived, waiting, groups, presets) = coroutineScope {
                val a = async { client.status() }
                val b = async { client.conversations() }
                val c = async { client.permissions() }
                val d = async { client.conversations(archived = true) }
                val e = async { client.waiting() }
                val f = async { client.groups() }
                val g = async { client.promptPresets() }
                Seven(a.await(), b.await(), c.await(), d.await(), e.await(), f.await(), g.await())
            }
            // Another ccc is in use since this was asked (or none): its answer is not that one's list.
            if (api !== client) return@guard
            _home.update {
                it.copy(
                    status = status, conversations = conversations, permissions = permissions, archived = archived,
                    waiting = waiting, ownGroups = groups.own, promptPresets = presets, loaded = true, unreachable = false,
                )
            }
            reachability.reached()
            statusRead = System.currentTimeMillis()
            loadUsage(client)
            loadMe(client)
            loadQuestions(client, null)
            if (_home.value.tab == HomeTab.TASKS) viewModelScope.launch { loadQueue() }
        }
    }

    /** Reads the terminals' questions, as the notifications do: of [change]'s conversations only (null: of all). */
    private var questionWatch: Pair<CccApi, io.github.icenux.ccc.data.QuestionWatch>? = null
    private val questionLook = Mutex()

    private fun loadQuestions(client: CccApi, change: Change?) {
        val watch = questionWatch?.takeIf { it.first === client }?.second
            ?: io.github.icenux.ccc.data.QuestionWatch({ client.conversations() }, { client.terminal(it).screen }).also { questionWatch = client to it }
        viewModelScope.launch {
            val asked = questionLook.withLock { optional { watch.look(change) } } ?: return@launch
            if (api === client) _home.update { it.copy(questions = asked) }
        }
    }

    /** When the status and the usage were last read (ms): after a mere change they are read again only now and then. */
    private var statusRead = 0L
    private var usageRead = 0L

    private fun loadMe(client: CccApi) {
        viewModelScope.launch {
            val me = optional { client.me() } ?: Me()  // an older ccc: the admin
            if (api === client) _home.update { it.copy(me = me) }
        }
    }

    private fun loadUsage(client: CccApi) {
        usageRead = System.currentTimeMillis()
        viewModelScope.launch {
            val usage = optional { client.usage() }
            if (api === client) _home.update { it.copy(usage = usage) }
        }
    }

    /**
     * The main screen after [change] of the events stream: the list of conversations, and of the rest only what
     * the change may have touched ([listFollowUp]) — not all seven requests of [refresh] for every line Claude
     * writes. The preset prompts are no conversation's: an event never changes them.
     */
    private suspend fun refreshFor(change: Change) {
        val client = api ?: return
        val before = _home.value
        if (!before.loaded) return refresh()  // nothing to compare with yet
        guard {
            val now = System.currentTimeMillis()
            if (change.conversations.isEmpty() && change.removed.isEmpty()) {
                // Only a new ccc version: it is the status that says so.
                val status = client.status()
                if (api === client) _home.update { it.copy(status = status) }
                statusRead = now
                return@guard
            }
            val conversations = client.conversations()
            if (api !== client) return@guard
            val follow = listFollowUp(change, before.conversations, before.archived, conversations)
            // The status also says whether the daemon runs and a restart is due, which no event tells.
            val wantStatus = change.update || follow.attention || now - statusRead >= STATUS_EVERY_MS
            val (status, archived, attention, groups) = coroutineScope {
                val a = if (wantStatus) async { client.status() } else null
                val b = if (follow.archived) async { client.conversations(archived = true) } else null
                val c = if (follow.attention) async { client.permissions() to client.waiting() } else null
                val d = if (follow.groups) async { client.groups() } else null
                Four(a?.await(), b?.await(), c?.await(), d?.await())
            }
            if (api !== client) return@guard
            if (status != null) statusRead = now
            _home.update {
                it.copy(
                    status = status ?: it.status, conversations = conversations, archived = archived ?: it.archived,
                    permissions = attention?.first ?: it.permissions, waiting = attention?.second ?: it.waiting,
                    ownGroups = groups?.own ?: it.ownGroups, unreachable = false,
                )
            }
            reachability.reached()
            loadQuestions(client, change)
            if (now - usageRead >= USAGE_EVERY_MS) loadUsage(client)
            if (_home.value.tab == HomeTab.TASKS) viewModelScope.launch { loadQueue() }
        }
    }

    // --- one conversation ----------------------------------------------------------------

    private var promptJob: Job? = null

    /**
     * An interactive Claude Code asks its questions (permissions, plans) in the terminal, which ccc's approvals
     * don't see: while the chat is open its screen is read every two seconds and a menu on it is offered here.
     */
    private fun watchPrompt(id: Int) {
        promptJob?.cancel()
        promptJob = viewModelScope.launch {
            while (true) {
                val state = _conversation.value
                if (state?.id != id) return@launch
                val client = api
                val interactive = hasTerminal(state.detail?.deliveryMode)
                if (foreground && client != null && interactive && _screens.value.lastOrNull() == Screen.Conversation(id)) {
                    // A look that failed (the network, an unreadable answer) ends neither the watching nor the app.
                    var found: io.github.icenux.ccc.data.TerminalPrompt? = null
                    apiFailure { found = io.github.icenux.ccc.data.TerminalPrompts.detect(client.terminal(id).screen) }
                    _conversation.update { if (it?.id == id && it.prompt != found) it.copy(prompt = found) else it }
                }
                delay(PROMPT_POLL_MS)
            }
        }
    }

    /**
     * Answer [shown] — the question the person saw — with option [number], or (null) cancel it with Esc. The
     * screen is read once more first: only when the same question is still there is anything typed (the
     * screen may have moved on since the last look, and a digit would answer something else).
     */
    fun answerPrompt(shown: io.github.icenux.ccc.data.TerminalPrompt, number: Int?) {
        val id = _conversation.value?.id ?: return
        _conversation.update { it?.copy(prompt = null) }
        action { client ->
            val now = io.github.icenux.ccc.data.TerminalPrompts.detect(client.terminal(id).screen)
            if (now == null || now.question != shown.question || now.options != shown.options) {
                _conversation.update { if (it?.id == id) it.copy(prompt = now) else it }
                _message.value = text(R.string.prompt_changed)
                return@action
            }
            if (number != null) client.terminalType(id, number.toString()) else client.terminalKeys(id, listOf("Escape"))
        }
    }

    private fun openConversation(id: Int) {
        _conversation.value = ConversationState(id)
        // Opened from anywhere, its "finished" notification is read: out of the shade too, not only out of the bell (#130).
        io.github.icenux.ccc.notify.WatchService.seen(getApplication(), id)
        watchPrompt(id)
        viewModelScope.launch {
            reloadConversation(id)
            guard { api?.markSeen(id) }
        }
    }

    /** One reload of the open conversation at a time: see [reloadConversation]. */
    private val conversationReload = Mutex()

    /**
     * The detail, and the messages after the last one shown (all of the newest at first).
     * It is called from the events stream and after a send or a decision, often at the same moment: two reloads
     * that read the same last index would both append the same new messages (and the list's keys would clash),
     * so they run one after another.
     */
    private suspend fun reloadConversation(id: Int) {
        val client = api ?: return
        guard {
            conversationReload.withLock {
                val detail = client.conversation(id)
                val shown = _conversation.value?.takeIf { it.id == id } ?: return@guard
                // After /clear (or any new session) the conversation's transcript is another one, counted from 0:
                // asking only for what follows the old last index returned nothing and the chat stood still.
                val sessionChanged = shown.detail != null && shown.detail.sessionId != detail.sessionId
                val last = shown.messages.lastOrNull()?.index?.takeUnless { sessionChanged }
                var fresh = client.messages(id, after = last)
                // Appended only when it continues what is shown. Not when the transcript is shorter than that
                // (replaced, not continued), nor when more came than one answer holds (the server sends the
                // newest only, so some would be missing in between): then it is loaded anew.
                val append = last != null && fresh.total > last && appendNewer(shown.messages, fresh.messages) != null
                if (last != null && !append) fresh = client.messages(id)
                _conversation.update { state ->
                    if (state == null || state.id != id) return@update state
                    val messages = (if (append) appendNewer(state.messages, fresh.messages) else null) ?: fresh.messages
                    state.copy(detail = detail, messages = messages)
                }
            }
        }
    }

    fun loadOlder() {
        val state = _conversation.value ?: return
        val first = state.messages.firstOrNull()?.index ?: return
        if (state.loadingOlder || first == 0) return
        val client = api ?: return
        _conversation.update { it?.copy(loadingOlder = true) }
        viewModelScope.launch {
            guard {
                val older = client.messages(state.id, before = first)
                _conversation.update {
                    // Only in front of the very list it was asked for: a new session (/clear) or a reload from the
                    // start meanwhile shows other messages, which these don't belong to.
                    if (it == null || it.id != state.id || it.detail?.sessionId != state.detail?.sessionId) it
                    else it.copy(messages = prependOlder(it.messages, older.messages))
                }
            }
            _conversation.update { if (it?.id == state.id) it.copy(loadingOlder = false) else it }
        }
    }

    /** Into the conversation's queue: Claude gets it when its turn comes. */
    fun send(text: String, onSent: () -> Unit) = deliver(text, onSent) { client, id -> client.send(id, text) }

    /** A message with pictures (base64, ChatImages.encode) into the queue; the text may be empty (#113). */
    fun sendImages(text: String, images: List<String>, onSent: () -> Unit) =
        deliver(text, onSent, withImages = images.isNotEmpty()) { client, id -> client.send(id, text, images) }

    /** A picture of the open conversation from ccc (ChatImages' paths); null when it can't be had. */
    suspend fun image(path: String): ByteArray? = api?.let { client -> runCatching { client.bytes(path) }.getOrNull() }

    /** Not into the queue but straight into the session, with Claude Code's "send now": Claude looks at it at once (it interrupts or backgrounds its work). */
    fun sendNow(text: String, onSent: () -> Unit) =
        deliver(text, onSent) { client, id -> client.terminalPaste(id, text, true, now = true) }

    /** [text] to the open conversation by [call], one at a time; [onSent] once ccc took it and the chat shows it. */
    private fun deliver(text: String, onSent: () -> Unit, withImages: Boolean = false, call: suspend (CccApi, Int) -> Unit) {
        val state = _conversation.value ?: return
        val client = api ?: return
        if ((text.isBlank() && !withImages) || state.sending) return
        _conversation.update { it?.copy(sending = true) }
        viewModelScope.launch {
            val sent = guard {
                call(client, state.id)
                reloadConversation(state.id)
            }
            _conversation.update { it?.copy(sending = false) }
            if (sent) onSent()
        }
    }

    /** Load the quick look at the tokens: the limits of the conversation's own account, never the default one's. */
    fun peekUsage() {
        val state = _conversation.value ?: return
        val client = api ?: return
        val account = state.detail?.account
        _conversation.update { if (it?.id == state.id) it.copy(peek = UsagePeek()) else it }
        viewModelScope.launch {
            val usage = async { optional { client.usage(account) } }
            val accounts = async { optional { client.accounts() } }
            val connected = accounts.await()?.accounts?.firstOrNull { it.name == (account ?: accounts.await()?.default) }?.statusline
            val loaded = UsagePeek(loading = false, usage = usage.await(), statusline = connected)
            _conversation.update { if (it?.id == state.id) it.copy(peek = loaded) else it }
        }
    }

    /** Connect ccc's status line for the conversation's account, so its context is reported from the next answer on. */
    fun connectStatusline(done: String) {
        val state = _conversation.value ?: return
        val client = api ?: return
        val account = state.detail?.account ?: return
        _conversation.update { if (it?.id == state.id) it.copy(peek = it.peek?.copy(connecting = true)) else it }
        viewModelScope.launch {
            val connected = guard { client.connectStatusline(account) }
            if (connected) _message.value = done
            _conversation.update {
                if (it?.id != state.id) it
                else it.copy(peek = it.peek?.copy(connecting = false, statusline = if (connected) true else it.peek.statusline))
            }
        }
    }

    /** [notRetried]: what to say when ccc had nothing to retry (an older ccc doesn't end a wait for a reset). */
    fun retry(notRetried: String) {
        val state = _conversation.value ?: return
        val client = api ?: return
        viewModelScope.launch {
            guard {
                if (!client.retry(state.id)) _message.value = notRetried
                reloadConversation(state.id)
            }
        }
    }

    // --- approvals -------------------------------------------------------------------------

    /** [then] hears whether ccc took the decision: the card goes away only then, and can be decided again otherwise. */
    fun decide(permission: Permission, decision: String, then: (Boolean) -> Unit = {}) {
        val client = api ?: return then(false)
        viewModelScope.launch {
            then(guard { client.decide(permission.id, decision) })
            // Also after a refusal: an approval decided elsewhere meanwhile is gone from the list then.
            refresh()
            _conversation.value?.takeIf { it.id == permission.conversationId }?.let { reloadConversation(it.id) }
        }
    }

    // --- a new conversation -------------------------------------------------------------------

    private fun loadLaunchOptions() {
        // Opened anew: why the last Start was refused is no news about this one.
        _newConversation.update { it.copy(error = "") }
        val client = api ?: return
        viewModelScope.launch {
            guard {
                val options = client.launchOptions()
                val projects = client.projects()
                val presets = client.launchPresets()
                val plugins = optional { client.plugins() } ?: io.github.icenux.ccc.data.Plugins()
                val accounts = optional { client.accounts() }
                val allowed = optional { client.allowedFolders() }
                _newConversation.update {
                    it.copy(options = options, projects = projects, presets = presets, plugins = plugins,
                        accounts = accounts, allowed = allowed)
                }
            }
        }
    }

    fun create(request: NewConversation) {
        val client = api ?: return
        if (_newConversation.value.creating) return
        _newConversation.update { it.copy(creating = true, error = "") }
        viewModelScope.launch {
            val ok = guard {
                val created = client.create(request)
                refresh()
                // The sheet may be gone by now (Back while it was starting): take away the sheet itself, not
                // whatever is on top — that left the new conversation as the only screen, with no way out of it.
                _screens.update { stack -> withoutNewConversation(stack) }
                open(Screen.Conversation(created.id))
            }
            _newConversation.update { it.copy(creating = false, error = if (ok) "" else _message.value.orEmpty()) }
        }
    }

    // --- the list: archive, filter, groups, what needs you -------------------------------------

    fun showTab(tab: HomeTab) {
        _home.update { it.copy(tab = tab) }
        if (tab == HomeTab.SESSIONS) more.loadSessions()
        if (tab == HomeTab.TASKS) {
            viewModelScope.launch { loadQueue() }
            if (_home.value.me.admin) more.loadRoutines()  // a restricted device has no routines (#364)
        }
    }

    /** Every conversation's waiting tasks: scheduled ones by time after the ones that may go now. */
    private suspend fun loadQueue() {
        val client = api ?: return
        val waiting = _home.value.conversations.filter { it.pending > 0 }
        val entries = optional {
            coroutineScope {
                waiting.map { c -> async { optional { c to client.tasks(c.id) } } }.awaitAll()
            }.filterNotNull().flatMap { (c, queue) ->
                queue.tasks.mapIndexed { i, task -> QueueEntry(c.id, c.name, task, i, c.paused || queue.paused) }
            }.sortedWith(compareBy({ it.task.notBefore != null }, { it.task.notBefore.orEmpty() }))
        } ?: return
        if (api !== client) return  // another ccc since: these are not its tasks
        _home.update { it.copy(queue = entries) }
    }

    /** A new task for [id] from the Tasks tab. */
    fun addTaskTo(id: Int, text: String, whenText: String, then: (Boolean) -> Unit = {}) {
        val client = api ?: return then(false)
        viewModelScope.launch {
            val added = guard { client.addTask(id, text, whenText) }
            then(added)  // the dialog closes only now: refused, it keeps what was typed
            if (added) {
                refresh()
                loadQueue()
            }
        }
    }

    fun setFilter(text: String) {
        _home.update { it.copy(filter = text) }
    }

    fun toggleFilterState(marker: Char) {
        _home.update { it.copy(filterStates = if (marker in it.filterStates) it.filterStates - marker else it.filterStates + marker) }
    }

    /** Open the conversation that needs you most (Alt+N in ccc). */
    fun openNextWaiting() {
        val next = _home.value.waiting.firstOrNull { w -> _conversation.value?.id != w.conversationId } ?: return
        open(Screen.Conversation(next.conversationId))
    }

    fun renameGroup(old: String, new: String) = action {
        it.renameGroup(old, new)
        refresh()
    }

    fun deleteGroup(name: String) = action {
        it.deleteGroup(name)
        refresh()
    }

    // --- one conversation: archive, delete, group, export, presets, @-mentions -------------------

    fun archive(id: Int, archived: Boolean) = action {
        // Move it between the lists at once; the refresh below corrects it if the server disagrees.
        val before = _home.value
        _home.update { home ->
            val moved = (home.conversations + home.archived).firstOrNull { c -> c.id == id }
            if (moved == null) home else home.copy(
                conversations = home.conversations.filterNot { c -> c.id == id } +
                    listOfNotNull(moved.copy(archived = archived).takeIf { !archived }),
                archived = home.archived.filterNot { c -> c.id == id } +
                    listOfNotNull(moved.copy(archived = archived).takeIf { archived }),
            )
        }
        orListsBack(before) { it.archive(id, archived) }
        refresh()
        if (_conversation.value?.id == id) reloadConversation(id)
    }

    fun delete(id: Int) = action {
        val before = _home.value
        _home.update { home ->
            home.copy(conversations = home.conversations.filterNot { c -> c.id == id },
                archived = home.archived.filterNot { c -> c.id == id })
        }
        orListsBack(before) { it.delete(id) }
        _screens.update { stack -> stack.filterNot { s -> s is Screen.Conversation && s.id == id } }
        if (_conversation.value?.id == id) _conversation.value = null
        refresh()
    }

    /**
     * [call], for which the lists were changed ahead of the answer: when it fails, nothing changed on the computer,
     * so the lists go back to what they were [before] and are read again (the error itself goes on to the snackbar).
     */
    private suspend fun orListsBack(before: HomeState, call: suspend () -> Unit) {
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _home.update { it.copy(conversations = before.conversations, archived = before.archived) }
            viewModelScope.launch { refresh() }
            throw e
        }
    }

    fun rename(id: Int, name: String) = action {
        it.rename(id, name)
        refresh()
        if (_conversation.value?.id == id) reloadConversation(id)
    }

    fun setGroup(id: Int, name: String?) = action {
        it.setGroup(id, name)
        refresh()
        if (_conversation.value?.id == id) reloadConversation(id)
    }

    fun export(id: Int) = action {
        _share.value = it.export(id)
    }

    /** Save the preset prompts, then show them in the conversations. */
    fun savePromptPresets(presets: List<PromptPreset>, then: (Boolean) -> Unit = {}) = more.savePromptPresets(presets) { ok ->
        if (ok) viewModelScope.launch { refresh() }
        then(ok)
    }

    fun shared() {
        _share.value = null
    }

    /** A preset prompt: sent at once, or [insert]ed into the message box. */
    fun usePreset(preset: PromptPreset, insert: (String) -> Unit) {
        if (preset.sendNow) send(preset.text) {} else insert(preset.text)
    }

    /** The conversation's slash commands, once (#132): an older ccc that has no list gets the usual few. */
    fun loadCommands() {
        val state = _conversation.value ?: return
        val client = api ?: return
        if (state.commands != null || loadingCommands?.isActive == true) return
        loadingCommands = viewModelScope.launch {
            val listed = try {
                client.slashCommands(state.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // 404: a ccc without the list. Anything else (offline): asked again at the next "/".
                if (e.code == 404) io.github.icenux.ccc.data.SlashCommands.OLDER_CCC else return@launch
            } catch (e: java.io.IOException) {
                return@launch
            }
            _conversation.update { if (it?.id == state.id && it.commands == null) it.copy(commands = listed) else it }
        }
    }

    private var loadingCommands: kotlinx.coroutines.Job? = null

    /** Offer files for the @-mention being typed (null: none being typed). */
    fun mention(query: String?) {
        mentioning?.cancel()
        val state = _conversation.value ?: return
        val client = api ?: return
        if (query == null) {
            _conversation.update { it?.copy(mentions = emptyList()) }
            return
        }
        mentioning = viewModelScope.launch {
            delay(200)
            val files = optional { client.files(state.id, query) } ?: emptyList()
            _conversation.update { if (it?.id == state.id) it.copy(mentions = files) else it }
        }
    }

    // --- the overview -----------------------------------------------------------------------------------------

    private suspend fun reloadOverview(id: Int) {
        val client = api ?: return
        // Not through guard {}: an older ccc has no overview, which is no error to show, the screen just
        // keeps what the list knows.
        optional { client.subagentRuns(id) }
            ?.let { runs -> _overview.update { if (it?.id == id) it.copy(subagents = runs) else it } }
        optional { client.overview(id) }
            ?.let { overview -> _overview.update { if (it?.id == id) it.copy(overview = overview) else it } }
    }

    // --- the subagents (ccc #286) ----------------------------------------------------------------------

    /** The overview's Subagents page ([runId] empty) or one run's; it follows the runs every few seconds while one of them is on top. */
    private fun openSubagents(id: Int, runId: String) {
        _subagents.update { old -> if (old?.id == id) old.copy(runId = runId, run = old.run?.takeIf { it.id == runId }) else RunsState(id, runId = runId) }
        subagentsPoll?.cancel()
        subagentsPoll = viewModelScope.launch {
            while (true) {
                if (foreground) reloadSubagents()  // not behind: nobody sees it, and the phone would keep asking
                delay(SUBAGENTS_POLL_MS)
                if (_screens.value.lastOrNull().let { it !is Screen.ConversationDetail && it !is Screen.SubagentRunDetail }) break
            }
        }
    }

    private suspend fun reloadSubagents() {
        val client = api ?: return
        val state = _subagents.value ?: return
        // optional {}, not runCatching: that one also catches the cancelling of this very poll, which then went on.
        val runs = optional { client.subagentRuns(state.id) }
        if (runs != null) _subagents.update { if (it?.id == state.id) it.copy(runs = runs, failed = false) else it }
        else _subagents.update { s -> if (s?.id == state.id && s.runs == null) s.copy(failed = true) else s }
        if (state.runId.isNotEmpty()) {
            optional { client.subagentRun(state.id, state.runId) }
                ?.let { run -> _subagents.update { if (it?.id == state.id && it.runId == state.runId) it.copy(run = run) else it } }
        }
    }

    // --- the task queue --------------------------------------------------------------------------------

    private suspend fun reloadTasks(id: Int) {
        val client = api ?: return
        guard {
            val tasks = client.tasks(id)
            _tasks.update { if (it?.id == id) it.copy(tasks = tasks) else it }
        }
    }

    /** [then] hears whether ccc took it: a dialog closes only then (refused, it keeps what was typed). */
    private fun taskAction(then: (Boolean) -> Unit = {}, block: suspend (CccApi, Int) -> Unit) {
        val id = _tasks.value?.id ?: return then(false)
        val client = api ?: return then(false)
        viewModelScope.launch {
            val ok = guard { block(client, id) }
            then(ok)
            if (ok) reloadTasks(id)
        }
    }

    fun addTask(text: String, whenText: String, then: (Boolean) -> Unit = {}) =
        taskAction(then) { client, id -> client.addTask(id, text, whenText) }

    fun editTask(taskId: Int, text: String, whenText: String, then: (Boolean) -> Unit = {}) =
        taskAction(then) { client, _ -> client.editTask(taskId, text, whenText) }

    fun removeTask(taskId: Int) = taskAction { client, _ -> client.removeTask(taskId) }

    fun moveTask(taskId: Int, delta: Int) = taskAction { client, _ -> client.moveTask(taskId, delta) }

    fun setPaused(value: Boolean) = taskAction { client, id -> client.switches(id, paused = value) }

    fun setAutoContinue(value: Boolean) = taskAction { client, id -> client.switches(id, autoContinue = value) }

    /** May ccc move the conversation to another account at a usage limit: null = as the settings say (ccc #416). */
    fun setSwitchAccount(value: Boolean?) = taskAction { client, id -> client.setSwitchAccount(id, value) }

    /** Move the open conversation to [account] with its whole history (ccc #416); [then] says whether ccc took it. */
    fun moveToAccount(account: String, then: (Boolean) -> Unit = {}) {
        val id = _tasks.value?.id ?: return then(false)
        val client = api ?: return then(false)
        viewModelScope.launch {
            val ok = guard { client.moveToAccount(id, account) }
            then(ok)
            refresh()
        }
    }

    // --- search ------------------------------------------------------------------------------------

    fun search(text: String) {
        searching?.cancel()
        _search.update { it.copy(query = text) }
        val client = api ?: return
        if (text.isBlank()) {
            _search.update { it.copy(hits = emptyList(), searching = false) }
            return
        }
        searching = viewModelScope.launch {
            delay(300)
            _search.update { it.copy(searching = true) }
            guard {
                val hits = client.search(text)
                _search.update { if (it.query == text) it.copy(hits = hits) else it }
            }
            _search.update { it.copy(searching = false) }
        }
    }

    // --- New conversation: presets, sessions to resume -----------------------------------------------

    /**
     * Another account for the new conversation: its own sessions, MCP servers, plugins and agents are what is offered
     * (each Claude account keeps its own) — forget the other one's and load them again.
     */
    fun chooseAccount(account: String?) {
        if (_newConversation.value.account == account) return
        _newConversation.update {
            it.copy(account = account, sessions = emptyList(), sessionsFor = "", mcpServers = emptyList(), mcpFor = "",
                agents = emptyList(), agentsFor = "")
        }
        val client = api ?: return
        viewModelScope.launch {
            val plugins = optional { client.plugins(account) } ?: io.github.icenux.ccc.data.Plugins()
            _newConversation.update { if (it.account == account) it.copy(plugins = plugins) else it }
        }
    }


    /**
     * One of the new conversation's lists that belong to a folder and an account: where the state keeps what it was
     * loaded for ([shownFor]) and the list itself ([show]), and what it was asked for last ([wanted]) — an answer for
     * another folder (an earlier, slower one) is not the list of the one typed now.
     */
    private class FolderList<T>(
        val shownFor: (NewConversationState) -> String,
        val show: (NewConversationState, List<T>, String) -> NewConversationState,
    ) {
        var wanted = ""
    }

    private val sessionList = FolderList<Session>({ it.sessionsFor }) { s, found, key -> s.copy(sessions = found, sessionsFor = key) }
    private val mcpList = FolderList<String>({ it.mcpFor }) { s, found, key -> s.copy(mcpServers = found, mcpFor = key) }
    private val agentList =
        FolderList<io.github.icenux.ccc.data.AgentBrief>({ it.agentsFor }) { s, found, key -> s.copy(agents = found, agentsFor = key) }

    fun loadSessions(path: String) = loadFor(sessionList, path) { client, account -> client.sessions(path, account) }

    fun loadMcpServers(path: String) = loadFor(mcpList, path) { client, account -> client.mcpServers(path, account) }

    fun loadAgents(path: String) = loadFor(agentList, path) { client, account -> client.agentsOf(path, account) }

    private fun <T> loadFor(list: FolderList<T>, path: String, call: suspend (CccApi, String?) -> List<T>) {
        val client = api ?: return
        val state = _newConversation.value
        val key = state.loadedFor(path)
        if (path.isNotBlank()) list.wanted = key
        if (path.isBlank() || list.shownFor(state) == key) return
        val account = state.account
        viewModelScope.launch {
            val found = folderCall(path, { list.wanted == key }) { call(client, account) }
            _newConversation.update { if (it.account == account && list.wanted == key) list.show(it, found, key) else it }
        }
    }

    /** A call an older ccc doesn't know: null when it fails (cancelling still cancels). */
    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * A folder-specific call; a 403 means the folder is not allowed: remember the server's words —
     * while the answer is still [wanted] (a late one for a folder typed before says nothing about this one).
     */
    private suspend fun <T> folderCall(path: String, wanted: () -> Boolean, block: suspend () -> List<T>): List<T> = try {
        block().also { if (wanted()) _newConversation.update { it.copy(folderDenied = "", deniedFor = "") } }
    } catch (e: ApiException) {
        if (e.code == 403 && wanted()) _newConversation.update { it.copy(folderDenied = e.message ?: "", deniedFor = path) }
        emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    // --- helpers -------------------------------------------------------------------------------

    /** Run an API call in the background, errors to the snackbar. */
    private fun action(block: suspend (CccApi) -> Unit) {
        val client = api ?: return
        viewModelScope.launch { guard { block(client) } }
    }


    /** Run [block]; a network or API error becomes the snackbar message. True when it went through. */
    private suspend fun guard(block: suspend () -> Unit): Boolean {
        val failure = apiFailure(block) ?: return true
        _message.value = describe(failure)
        if (unreached(failure)) serverFailed()
        return false
    }

    /** A failed call ([apiFailure]) as the person is told it. */
    private fun describe(e: Exception): String = failureText(e)?.let(::text) ?: e.message.orEmpty()

    private fun text(id: Int): String = getApplication<Application>().getString(id)

    /**
     * The client of the signed-in phone: a 401 from it means the token was revoked on the computer.
     * The callback is bound to this very client: a late 401 of an old one (an in-flight request from
     * before a sign-out or a new pairing) must not sign out the session that replaced it.
     */
    private fun api(server: String, token: String): CccApi {
        lateinit var client: CccApi
        client = CccApi(server, token, onUnauthorized = { viewModelScope.launch { if (api === client) tokenRevoked() } })
        return client
    }

    /** ccc refused our token: forget it, show the sign-in screen with the reason, stop asking. */
    private fun tokenRevoked() {
        if (api == null) return
        signOut()
        _message.value = text(R.string.error_token)
    }
}
