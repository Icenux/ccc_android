package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.Analytics
import io.github.icenux.ccc.data.ApiException
import io.github.icenux.ccc.data.CccApi
import io.github.icenux.ccc.data.CccSettings
import io.github.icenux.ccc.data.Goals
import io.github.icenux.ccc.data.LiveSession
import io.github.icenux.ccc.data.Note
import io.github.icenux.ccc.data.PromptPreset
import io.github.icenux.ccc.data.Reviews
import io.github.icenux.ccc.data.Pipeline
import io.github.icenux.ccc.data.PipelineRun
import io.github.icenux.ccc.data.Routine
import io.github.icenux.ccc.data.Routines
import io.github.icenux.ccc.data.Subagent
import io.github.icenux.ccc.data.SubagentOptions
import io.github.icenux.ccc.data.WorkflowTemplate
import io.github.icenux.ccc.data.Workflows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

private const val TERMINAL_REFRESH_MS = 1_000L
private const val TERMINAL_HISTORY_LINES = 2_000
private const val TERMINAL_HISTORY_EVERY = 10

/** Conversation [id]'s Claude Code as last seen; [error] when it can't be shown. */
data class TerminalState(val id: Int, val terminal: io.github.icenux.ccc.data.Terminal? = null, val error: String? = null)

/** A conversation's reviews, goals and workflows. */
data class AgentsState(
    val id: Int,
    val reviews: Reviews? = null,
    val goals: Goals? = null,
    val workflows: Workflows? = null,
    val templates: List<WorkflowTemplate> = emptyList(),
)

/** The agents (files in .claude/agents) of [path]'s project and the user's; [editing] is one opened with its prompt. */
data class SubagentsState(
    val path: String = "",
    val agents: List<Subagent>? = null,
    val options: SubagentOptions? = null,
    val editing: Subagent? = null,
)

/** The notes list ([query] filters it), and the note being written ([open]; one without a version is new). */
data class NotesState(
    val query: String = "",
    val notes: List<Note>? = null,
    val open: Note? = null,
    /** The notes' archive instead of the list: its notes are read, restored or removed, not written. */
    val archived: Boolean = false,
)

/**
 * The state of the screens beyond the conversations (agents, routines, live
 * sessions, analytics, ccc's settings), owned by [AppViewModel]: [run]
 * calls the API with its error handling, [say] shows a message.
 */
/** The workflows (Icenux/ccc_TUI#435): the list, the one open ([name]) with its [runs], and the run open. */
data class PipelinesState(
    val list: List<Pipeline>? = null,
    val name: String? = null,
    val runs: List<PipelineRun>? = null,
    val run: PipelineRun? = null,
)

class MoreModel(
    private val scope: CoroutineScope,
    private val run: suspend (suspend (CccApi) -> Unit) -> Boolean,
    private val say: (String) -> Unit,
) {
    private val _agents = MutableStateFlow<AgentsState?>(null)
    val agents: StateFlow<AgentsState?> = _agents.asStateFlow()

    private val _routines = MutableStateFlow<Routines?>(null)
    val routines: StateFlow<Routines?> = _routines.asStateFlow()

    private val _pipelines = MutableStateFlow(PipelinesState())
    val pipelines: StateFlow<PipelinesState> = _pipelines.asStateFlow()

    private val _subagents = MutableStateFlow(SubagentsState())
    val subagents: StateFlow<SubagentsState> = _subagents.asStateFlow()

    private val _sessions = MutableStateFlow<List<LiveSession>?>(null)
    val sessions: StateFlow<List<LiveSession>?> = _sessions.asStateFlow()

    private val _analytics = MutableStateFlow<Analytics?>(null)
    val analytics: StateFlow<Analytics?> = _analytics.asStateFlow()

    private val _terminal = MutableStateFlow<TerminalState?>(null)
    val terminal: StateFlow<TerminalState?> = _terminal.asStateFlow()
    private var watching: Job? = null

    private val _settings = MutableStateFlow<CccSettings?>(null)
    val settings: StateFlow<CccSettings?> = _settings.asStateFlow()

    private fun go(block: suspend (CccApi) -> Unit) {
        scope.launch { run(block) }
    }

    // --- agents ----------------------------------------------------------------------------

    fun openAgents(id: Int) {
        _agents.value = AgentsState(id)
        // Everywhere below: the call first, then update {} with its result. update {} runs its block again when the
        // state changed meanwhile, and a request inside it was then sent twice (a note created twice: 409).
        go { api ->
            val templates = api.workflowTemplates()
            _agents.update { if (it?.id == id) it.copy(templates = templates) else it }
        }
        scope.launch { reloadAgents(id) }
    }

    fun closeAgents() {
        _agents.value = null
    }

    private val _notes = MutableStateFlow(NotesState())
    val notes: StateFlow<NotesState> = _notes.asStateFlow()

    suspend fun reloadAgents(id: Int) {
        if (_agents.value?.id != id) return
        run { api ->
            val reviews = api.reviews(id)
            val goals = api.goals(id)
            val workflows = api.workflows(id)
            _agents.update { if (it?.id == id) it.copy(reviews = reviews, goals = goals, workflows = workflows) else it }
        }
    }

    /** [then] hears whether ccc took it: what was typed for it is kept until then. */
    private fun agentAction(then: (Boolean) -> Unit = {}, block: suspend (CccApi, Int) -> Unit) {
        val id = _agents.value?.id ?: return then(false)
        scope.launch {
            val ok = run { api -> block(api, id) }
            then(ok)
            if (ok) reloadAgents(id)
        }
    }

    fun requestReview(instructions: String, untilPass: Boolean, rounds: Int?, then: (Boolean) -> Unit = {}) =
        agentAction(then) { api, id -> api.requestReview(id, instructions, untilPass, rounds) }

    fun stopReview() = agentAction { api, id -> api.stopReview(id) }

    fun applyReview(reviewId: Int) = agentAction { api, _ -> api.applyReview(reviewId) }

    fun startGoal(goal: String, check: String, rounds: Int?, then: (Boolean) -> Unit = {}) =
        agentAction(then) { api, id -> api.startGoal(id, goal, check, rounds) }

    fun stopGoal() = agentAction { api, id -> api.stopGoal(id) }

    fun startWorkflow(template: String, task: String, check: String, rounds: Int?, then: (Boolean) -> Unit = {}) =
        agentAction(then) { api, id -> api.startWorkflow(id, template, task, check, rounds) }

    fun answerWorkflow(approve: Boolean, note: String, then: (Boolean) -> Unit = {}) =
        agentAction(then) { api, id -> api.answerWorkflow(id, approve, note) }

    fun stopWorkflow() = agentAction { api, id -> api.stopWorkflow(id) }

    // --- routines ----------------------------------------------------------------------------

    fun loadRoutines() = go { api -> _routines.value = api.routines() }

    /** [then] hears whether ccc took it (the dialog stays open with what was typed when it did not). */
    fun saveRoutine(routine: Routine, then: (Boolean) -> Unit = {}) {
        scope.launch {
            then(run { api -> _routines.value = if (routine.id == 0) api.addRoutine(routine) else api.editRoutine(routine) })
        }
    }

    fun deleteRoutine(id: Int) = go { api -> _routines.value = api.deleteRoutine(id) }

    fun enableRoutine(id: Int, enabled: Boolean) = go { api -> _routines.value = api.enableRoutine(id, enabled) }

    fun runRoutine(id: Int) = go { api ->
        say(api.runRoutine(id).label)
        _routines.value = api.routines()
    }

    // --- workflows: ccc's automations (Icenux/ccc_TUI#435) ------------------------------------------

    fun loadPipelines() = go { api -> val list = api.pipelines(); _pipelines.update { it.copy(list = list) } }

    /** One workflow and its runs. */
    fun openPipeline(name: String) {
        _pipelines.update { it.copy(name = name, runs = if (it.name == name) it.runs else null) }
        if (_pipelines.value.list == null) loadPipelines()
        go { api ->
            val runs = api.pipelineRuns(name)
            _pipelines.update { if (it.name == name) it.copy(runs = runs) else it }
        }
    }

    fun openPipelineRun(id: Int) {
        _pipelines.update { it.copy(run = it.run?.takeIf { run -> run.id == id }) }
        go { api -> show(api.pipelineRun(id)) }
    }

    /** Start [name] with [inputs]; [then] gets the new run's id (null: ccc refused, the form stays). */
    fun runPipeline(name: String, inputs: Map<String, String>, then: (Int?) -> Unit = {}) {
        scope.launch {
            var started: PipelineRun? = null
            run { api -> started = api.runPipeline(name, inputs); show(started!!) }
            then(started?.id)
            if (started != null) openPipeline(name)
        }
    }

    fun stopPipelineRun(id: Int) = go { api -> show(api.stopPipelineRun(id)) }

    /** [then] hears whether ccc took the answer (the note stays in the dialog when it did not). */
    fun answerPipelineRun(id: Int, approve: Boolean, note: String, then: (Boolean) -> Unit = {}) {
        scope.launch { then(run { api -> show(api.answerPipelineRun(id, approve, note)) }) }
    }

    /** A workflow or a run changed on the computer: what is open is read again. */
    fun pipelinesChanged() {
        val state = _pipelines.value
        if (state.list != null) loadPipelines()
        state.name?.let { name -> go { api -> val runs = api.pipelineRuns(name); _pipelines.update { if (it.name == name) it.copy(runs = runs) else it } } }
        state.run?.let { open -> go { api -> show(api.pipelineRun(open.id)) } }
    }

    private fun show(run: PipelineRun) = _pipelines.update { state ->
        state.copy(run = run, runs = state.runs?.map { if (it.id == run.id) run.copy(nodes = emptyList(), input = emptyMap()) else it })
    }

    // --- notes (ccc's Markdown files, ccc #223) ----------------------------------------------------

    /** The list, or with [archived] the notes' archive. */
    fun openNotes(archived: Boolean = false) {
        if (_notes.value.archived != archived) _notes.update { NotesState(query = it.query, archived = archived) }
        loadNotes(_notes.value.query)
    }

    fun loadNotes(query: String) {
        _notes.update { it.copy(query = query) }
        val archived = _notes.value.archived
        go { api ->
            val found = api.notes(query, archived)
            _notes.update { if (it.query == query && it.archived == archived) it.copy(notes = found) else it }
        }
    }

    /** Open one note whole (the list has no text). */
    fun openNote(path: String) {
        val archived = _notes.value.archived
        go { api ->
            val note = api.note(path, archived)
            _notes.update { if (it.archived == archived) it.copy(open = note) else it }
        }
    }

    /** Into the archive, or ([archived] false) back into the list; the note closes. */
    fun archiveNote(note: Note, archived: Boolean) = go { api ->
        api.archiveNote(note.path, archived)
        _notes.update { it.copy(open = null) }
        loadNotes(_notes.value.query)
    }

    /** Start a note under [typed] (a name, folders with /); nothing exists until it is saved. */
    fun newNote(typed: String) {
        val path = Note.pathOf(typed)
        if (path.isNotEmpty()) _notes.update { it.copy(open = Note(path)) }
    }

    fun closeNote() {
        _notes.update { it.copy(open = null) }
        loadNotes(_notes.value.query)
    }

    /**
     * Save [note] with [content]. A note changed on the computer meanwhile is not overwritten: the edit is kept as a note of its
     * own next to it ([conflictSaid] tells where). [then] says whether it worked (the editor stays open when it did not).
     */
    fun saveNote(note: Note, content: String, conflictSaid: (String) -> String, then: (Boolean) -> Unit = {}) {
        scope.launch {
            val ok = run { api ->
                if (note.isNew) {
                    val created = api.createNote(note.path, content)
                    _notes.update { it.copy(open = created) }
                } else {
                    try {
                        val updated = api.updateNote(note.path, content, note.version)
                        _notes.update { it.copy(open = updated) }
                    } catch (e: ApiException) {
                        if (e.code != 409) throw e
                        var number = 1
                        var copy = Note.conflictPath(note.path, number)
                        while (true) {
                            try {
                                api.createNote(copy, content)
                                break
                            } catch (again: ApiException) {
                                if (again.code != 409 || number >= 99) throw again
                                copy = Note.conflictPath(note.path, ++number)
                            }
                        }
                        say(conflictSaid(copy))
                        _notes.update { it.copy(open = null) }
                    }
                }
            }
            if (ok) loadNotes(_notes.value.query)
            then(ok)
        }
    }

    fun renameNote(note: Note, typed: String, then: (Boolean) -> Unit = {}) {
        val to = Note.pathOf(typed)
        if (to.isEmpty() || to == note.path) return
        if (note.isNew) {
            // Not on the computer yet: it is only named again (what is typed stays).
            _notes.update { it.copy(open = it.open?.copy(path = to)) }
            then(true)
            return
        }
        scope.launch {
            val ok = run { api ->
                val renamed = api.renameNote(note.path, to)
                _notes.update { it.copy(open = renamed) }
            }
            if (ok) loadNotes(_notes.value.query)
            then(ok)
        }
    }

    fun deleteNote(note: Note) = go { api ->
        api.deleteNote(note.path, _notes.value.archived)
        _notes.update { it.copy(open = null) }
        loadNotes(_notes.value.query)
    }

    // --- agents (the files in .claude/agents) ------------------------------------------------------

    /** What a new agent is offered, once; the list itself is loaded for the folder the screen shows. */
    fun openSubagents() {
        if (_subagents.value.options == null) go { api ->
            val options = api.subagentOptions()
            _subagents.update { it.copy(options = options) }
        }
    }

    /** The agents for [path] (a folder; "" = only the user's). */
    fun loadSubagents(path: String) {
        _subagents.update { it.copy(path = path, agents = null) }
        go { api ->
            showSubagents(path, api.subagents(path))
        }
    }

    private fun reloadSubagents() {
        val path = _subagents.value.path
        go { api -> showSubagents(path, api.subagents(path)) }
    }

    /** The list loaded for [path], unless another folder is shown by now. */
    private fun showSubagents(path: String, found: List<Subagent>) {
        _subagents.update { if (it.path == path) it.copy(agents = found) else it }
    }

    /** Open one agent for editing: the list has no prompts, so it is fetched whole. */
    fun editSubagent(agent: Subagent) {
        val path = _subagents.value.path
        go { api ->
            val whole = api.subagent(agent.scope, agent.name, path)
            _subagents.update { if (it.path == path) it.copy(editing = whole) else it }
        }
    }

    fun closeSubagent() = _subagents.update { it.copy(editing = null) }

    /** [restartHint] is said when the agent is the first in a new folder (Claude Code has to be restarted to see it). */
    fun createSubagent(agent: Subagent, restartHint: String, then: (Boolean) -> Unit = {}) {
        val path = _subagents.value.path
        scope.launch {
            val ok = run { api ->
                val made = api.createSubagent(agent, path)
                if (made.newFolder) say(restartHint)
                showSubagents(path, api.subagents(path))
            }
            then(ok)
        }
    }

    fun saveSubagent(agent: Subagent) {
        val path = _subagents.value.path
        scope.launch {
            val ok = run { api -> api.editSubagent(agent, path) }
            if (ok) { closeSubagent(); reloadSubagents() }
        }
    }

    fun deleteSubagent(agent: Subagent) {
        val path = _subagents.value.path
        go { api ->
            api.deleteSubagent(agent.scope, agent.name, path)
            showSubagents(path, api.subagents(path))
        }
    }

    /** The instructions for a new agent; [then] gets them, or null when ccc could not (the error is shown). */
    fun subagentPrompt(description: String, access: String, claude: Boolean, then: (String?) -> Unit) {
        scope.launch {
            var text: String? = null
            run { api -> text = api.subagentPrompt(description, access, claude).prompt }
            then(text)
        }
    }

    // --- live sessions -------------------------------------------------------------------------

    fun loadSessions() = go { api -> _sessions.value = api.liveSessions() }

    /** [then] hears whether ccc took the prompt (what was typed is kept when it did not). */
    fun promptSession(sessionId: String, prompt: String, done: String, then: (Boolean) -> Unit = {}) {
        scope.launch {
            then(run { api ->
                api.promptLiveSession(sessionId, prompt)
                say(done)
            })
        }
    }

    // --- analytics -------------------------------------------------------------------------------

    fun loadAnalytics(year: Int? = null, month: Int? = null) = go { api -> _analytics.value = api.analytics(year, month) }

    private val _accountUsage = MutableStateFlow<List<io.github.icenux.ccc.data.AccountUsage>?>(null)
    /** Each Claude account's usage limits, for the Analytics (#109); null until read (or with an older ccc). */
    val accountUsage: StateFlow<List<io.github.icenux.ccc.data.AccountUsage>?> = _accountUsage.asStateFlow()

    /** Every account's limits, each as Anthropic reports them for it: an account ccc can't read shows as unknown. */
    fun loadAccountUsage() = go { api ->
        val accounts = runCatching { api.accounts() }.getOrNull() ?: return@go  // an older ccc: the default's alone
        _accountUsage.value = kotlinx.coroutines.coroutineScope {
            accounts.accounts.filter { it.kind == "claude" }.map { account ->
                async { io.github.icenux.ccc.data.AccountUsage(account, runCatching { api.usage(account.name) }.getOrNull(),
                    account.name == accounts.default) }
            }.map { it.await() }
        }
    }

    fun archiveAnalytics(done: String) = go { api ->
        api.archiveAnalytics()
        say(done)
    }

    // --- Claude Code's terminal ----------------------------------------------------------------------

    /** Show conversation [id]'s Claude Code, refreshed every second while [visible]. */
    fun openTerminal(id: Int, api: () -> CccApi?, visible: () -> Boolean) {
        _terminal.value = TerminalState(id)
        watching?.cancel()
        watching = scope.launch {
            var round = 0
            while (true) {
                val client = api()
                if (visible() && client != null) {
                    // The lines above the screen change slowly and are heavy: asked for now and then, kept between.
                    val withHistory = round % TERMINAL_HISTORY_EVERY == 0
                    round++
                    // A failure (also an answer the app cannot read) is shown above the screen; the watching goes on.
                    apiFailure {
                        val fetched = client.terminal(id, if (withHistory) TERMINAL_HISTORY_LINES else 0)
                        _terminal.update {
                            if (it?.id != id) it else {
                                val shown = if (withHistory) fetched else fetched.copy(history = it.terminal?.history.orEmpty())
                                it.copy(terminal = shown, error = null)
                            }
                        }
                    }?.let { failure -> _terminal.update { if (it?.id == id) it.copy(error = failure.message) else it } }
                }
                delay(TERMINAL_REFRESH_MS)
            }
        }
    }

    fun closeTerminal() {
        watching?.cancel()
        _terminal.value = null
    }

    private fun terminalInput(then: (Boolean) -> Unit = {}, block: suspend (CccApi, Int) -> io.github.icenux.ccc.data.Terminal) {
        val id = _terminal.value?.id ?: return then(false)
        scope.launch {
            then(run { api ->
                val shown = block(api, id)
                _terminal.update { if (it?.id == id) it.copy(terminal = shown.copy(history = it.terminal?.history.orEmpty()), error = null) else it }
            })
        }
    }

    /**
     * Sent from the terminal: at once (Claude Code's "send now"), never waiting for the turn — the bolt.
     * [then] hears whether it got there (the draft is kept when it did not).
     */
    fun terminalPaste(text: String, submit: Boolean, then: (Boolean) -> Unit = {}) =
        terminalInput(then) { api, id -> api.terminalPaste(id, text, submit, now = submit) }

    fun terminalKeys(keys: List<String>) = terminalInput { api, id -> api.terminalKeys(id, keys) }

    fun terminalType(text: String) = terminalInput { api, id -> api.terminalType(id, text) }

    // --- settings -----------------------------------------------------------------------------------

    /** So an earlier visit's values aren't shown while the current ones load. */
    fun clearSettings() { _settings.value = null }

    /** Another ccc is in use now (#80): nothing of the one before may be shown. */
    fun forgetServer() {
        closeTerminal()
        _agents.value = null
        _routines.value = null
        _subagents.value = SubagentsState()
        _sessions.value = null
        _analytics.value = null
        _accountUsage.value = null
        _settings.value = null
        _notes.value = NotesState()
    }

    fun loadSettings() = go { api -> _settings.value = api.settings() }

    /** [then] hears whether ccc took the changes (the form keeps what was typed when it did not). */
    fun changeSettings(changes: Map<String, JsonElement>, done: String, then: (Boolean) -> Unit = {}) {
        scope.launch {
            then(run { api ->
                _settings.value = api.changeSettings(changes)
                say(done)
            })
        }
    }

    /** "telegram-test", "telegram-off", "discord-test", "discord-off". */
    fun settingsAction(action: String, done: String) = go { api ->
        api.settingsAction(action)
        _settings.value = api.settings()
        say(done)
    }

    /** [then] hears whether ccc took the list. */
    fun savePromptPresets(presets: List<PromptPreset>, then: (Boolean) -> Unit) {
        scope.launch { then(run { api -> api.savePromptPresets(presets) }) }
    }

    fun deleteLaunchPreset(name: String) = go { api ->
        api.deleteLaunchPreset(name)
        _settings.value = api.settings()
    }
}
