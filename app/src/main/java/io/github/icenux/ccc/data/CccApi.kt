package io.github.icenux.ccc.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * An error answer of ccc's API; [message] is ccc's own text, in its language. [fromCcc] says that ccc itself
 * answered (its JSON error): false for an answer of something standing in its place — a proxy, a captive portal,
 * another web — whose 401 says nothing about this phone's token (#37), and for an answer that can't be read
 * (then with no [message]: there is nothing of ccc's to show).
 */
class ApiException(val code: Int, message: String?, val fromCcc: Boolean = false) : IOException(message)

/**
 * The address is one, but plain http to somewhere [Cleartext] doesn't let it go. A kind of its own, so that the
 * person is told what to do about it (https, or the tailnet) and not that what they typed is no address.
 */
class PlainHttpRefused(server: String) : IllegalArgumentException(server)

/** ccc sends a keepalive every 15 s; the events stream silent for this long is dead. */
private const val STREAM_SILENCE_SECONDS = 45L

/**
 * ccc's HTTP API (src/ccc/api.py) at [server] — e.g.
 * https://computer.tailnet.ts.net, with or without /api/v1 — signed in
 * with [token] (`ccc api token`, or the one POST /pair gave this phone).
 * Throws IllegalArgumentException for a [server] that is no address, and its [PlainHttpRefused] for a plain http
 * one outside a private network ([Cleartext]).
 */
class CccApi(
    server: String,
    private val token: String = "",
    private val client: OkHttpClient = defaultClient,
    /** Called (on any thread) when ccc refuses the token with 401: this phone was signed out on the computer. */
    private val onUnauthorized: () -> Unit = {},
) {
    // Plain http only where Cleartext lets it: whatever way the address came (typed, scanned, saved), the token
    // never leaves readable for anywhere else.
    private val base: HttpUrl = (baseUrl(server) ?: throw IllegalArgumentException(server))
        .also { if (!it.isHttps && !Cleartext.allowed(it.host)) throw PlainHttpRefused(server) }
    // The events stream stays open, but ccc sends a keepalive every 15 s: three missed ones mean the connection
    // died silently (sleeping phone, Wi-Fi/Tailscale switch). Without a timeout it hung for ever, showed "live"
    // and the conversation stayed "working" long after Claude Code had finished (#36).
    private val streamClient = client.newBuilder().readTimeout(STREAM_SILENCE_SECONDS, TimeUnit.SECONDS).build()

    suspend fun status(): Status = get("status")

    /** What this device may (Icenux/ccc_TUI#364); an older ccc answers 404: every device is the admin there. */
    suspend fun me(): Me = get("me")

    /** Trade the one-time [code] of a QR code for a token of this phone's own (the one call that needs no token). */
    suspend fun pair(code: String, name: String): PairResult = call(
        Request.Builder().url(base.newBuilder().addPathSegments("pair").build())
            .header("Accept-Language", phoneLanguage())
            .post(body("code" to JsonPrimitive(code), "name" to JsonPrimitive(name)).toRequestBody(JSON)).build(),
    )

    /**
     * The phones signed in, this one marked [Device.current]; with [history] also the signed-out ones
     * ([Device.revokedAt] set; an older ccc without the history just sends none).
     */
    suspend fun devices(): List<Device> = get<Devices>("devices").devices

    /** Sign a phone out at once (this one too). */
    suspend fun removeDevice(id: Int) {
        call<Unit>(request("devices/$id").delete().build())
    }

    /** Update ccc (git pull, install, restart); an error says why not (a task is running …). */
    suspend fun applyUpdate(): UpdateResult = post("update", "{}")

    /** Restart ccc's services (after an upgrade of the package); an error says why not (a task is running …). */
    suspend fun restart(): UpdateResult = post("restart", "{}")

    suspend fun conversations(archived: Boolean = false): List<Conversation> =
        get("conversations", if (archived) mapOf("archived" to "1") else emptyMap())

    suspend fun conversation(id: Int): ConversationDetail = get("conversations/$id")

    /** The conversation at a glance: now, changes, usage, errors (older ccc: 404). */
    suspend fun overview(id: Int): Overview = get("conversations/$id/overview")

    /** What the conversation's subagents did, oldest first (ccc #286; an older ccc: 404). */
    suspend fun subagentRuns(id: Int): SubagentRuns = get("conversations/$id/subagents")

    /** One subagent run with its prompt, steps and result. */
    suspend fun subagentRun(id: Int, agentId: String): SubagentRun = get("conversations/$id/subagents/$agentId")

    /** Transcript events: the newest [limit], or those after / before an index. */
    suspend fun messages(id: Int, after: Int? = null, before: Int? = null, limit: Int = 100): Messages =
        get(
            "conversations/$id/messages",
            buildMap {
                after?.let { put("after", it.toString()) }
                before?.let { put("before", it.toString()) }
                put("limit", limit.toString())
            },
        )

    suspend fun send(id: Int, text: String, images: List<String> = emptyList()) {
        // Without images the body an older ccc knows.
        val body = if (images.isEmpty()) json.encodeToString(TextBody.serializer(), TextBody(text))
        else json.encodeToString(MessageBody.serializer(), MessageBody(text, images))
        post<Unit>("conversations/$id/messages", body)
    }

    /** A file ccc gives as it is (a conversation's picture, ChatImages' paths), not JSON. */
    suspend fun bytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(request(path).get().build()).execute().use { response ->
            if (!response.isSuccessful) throw error(response.code, response.body.string())
            response.body.bytes()
        }
    }

    /** False when ccc had nothing to retry (the conversation was neither stopped nor waiting). */
    suspend fun retry(id: Int): Boolean = post<Retried>("conversations/$id/retry", "{}").retried

    suspend fun markSeen(id: Int) {
        post<Unit>("conversations/$id/seen", "{}")
    }

    suspend fun create(request: NewConversation): ConversationDetail =
        post("conversations", json.encodeToString(NewConversation.serializer(), request))

    /** Into the Archive (true) or back (false). */
    suspend fun archive(id: Int, archived: Boolean): ConversationDetail =
        post("conversations/$id/archive", """{"archived":$archived}""")

    /** The conversation's new name in ccc. */
    suspend fun rename(id: Int, name: String): ConversationDetail =
        post("conversations/$id/rename", json.encodeToString(NameBody.serializer(), NameBody(name)))

    /** Out of ccc with its tasks and history (not while it runs); Claude Code's transcript stays. */
    suspend fun delete(id: Int) {
        call<Unit>(request("conversations/$id").delete().build())
    }

    /** Into an own group ([name], made if new), or out of it (null). */
    suspend fun setGroup(id: Int, name: String?): ConversationDetail =
        post("conversations/$id/group", json.encodeToString(NameBody.serializer(), NameBody(name)))

    suspend fun groups(): Groups = get("groups")

    suspend fun renameGroup(old: String, new: String): Groups =
        post("groups/rename", json.encodeToString(RenameBody.serializer(), RenameBody(old, new)))

    suspend fun deleteGroup(name: String): Groups =
        post("groups/delete", json.encodeToString(NameBody.serializer(), NameBody(name)))

    suspend fun search(text: String): List<SearchHit> = get("search", mapOf("q" to text))

    suspend fun export(id: Int): Export = get("conversations/$id/export")

    /** Files of the conversation's folder for an @-mention, best first. */
    suspend fun files(id: Int, text: String): List<String> = get("conversations/$id/files", mapOf("q" to text))

    /** The slash commands a message of the conversation can use, as its Claude Code names them (#132). */
    suspend fun slashCommands(id: Int): SlashCommandList = get("conversations/$id/commands")

    suspend fun waiting(): List<Waiting> = get("waiting")

    suspend fun promptPresets(): List<PromptPreset> = get("prompt-presets")

    suspend fun launchPresets(): LaunchPresets = get("launch-presets")

    /** Each Claude account has its own MCP servers, plugins, agents and sessions: [account] null = the default one. */
    private fun withAccount(query: Map<String, String>, account: String?) =
        if (account == null) query else query + ("account" to account)

    suspend fun mcpServers(path: String, account: String? = null): List<String> =
        get("mcp-servers", withAccount(mapOf("path" to path), account))

    suspend fun plugins(account: String? = null): Plugins = get("plugins", withAccount(emptyMap(), account))

    suspend fun agentsOf(path: String, account: String? = null): List<AgentBrief> =
        get("agents", withAccount(mapOf("path" to path), account))

    suspend fun sessions(path: String, account: String? = null): List<Session> =
        get("sessions", withAccount(mapOf("path" to path), account))

    suspend fun tasks(id: Int): Tasks = get("conversations/$id/tasks")

    /** [whenText]: empty (as soon as possible), HH:MM, YYYY-MM-DD HH:MM or "reset". */
    suspend fun addTask(id: Int, text: String, whenText: String) {
        post<Unit>("conversations/$id/tasks", body("text" to JsonPrimitive(text), "when" to JsonPrimitive(whenText)))
    }

    suspend fun editTask(taskId: Int, text: String, whenText: String): Tasks =
        post("tasks/$taskId", body("text" to JsonPrimitive(text), "when" to JsonPrimitive(whenText)))

    suspend fun removeTask(taskId: Int): Tasks = call(request("tasks/$taskId").delete().build())

    suspend fun moveTask(taskId: Int, delta: Int): Tasks = post("tasks/$taskId/move", body("delta" to JsonPrimitive(delta)))

    suspend fun switches(id: Int, paused: Boolean? = null, autoContinue: Boolean? = null): Tasks =
        post(
            "conversations/$id/switches",
            body(*listOfNotNull(paused?.let { "paused" to JsonPrimitive(it) },
                autoContinue?.let { "auto_continue" to JsonPrimitive(it) }).toTypedArray()),
        )

    /** May ccc move the conversation to another account at a usage limit (ccc #416): null = as the settings say. */
    suspend fun setSwitchAccount(id: Int, value: Boolean?): Tasks =
        post("conversations/$id/switches", body("switch_account" to (value?.let { JsonPrimitive(it) } ?: JsonNull)))

    /**
     * Move the conversation to another Claude account with its whole history (ccc #416; "" = the one ccc was
     * started with). ccc does it once Claude isn't working in it — until then [ConversationDetail.switchTo] says
     * where it goes; 409 when it can't.
     */
    suspend fun moveToAccount(id: Int, account: String): ConversationDetail =
        post("conversations/$id/account", body("account" to JsonPrimitive(account)))

    // --- reviews, goals, workflows, questions ----------------------------------------------

    suspend fun reviews(id: Int): Reviews = get("conversations/$id/reviews")

    suspend fun requestReview(id: Int, instructions: String, untilPass: Boolean, rounds: Int?): Reviews =
        post("conversations/$id/reviews", body("instructions" to JsonPrimitive(instructions),
            "until_pass" to JsonPrimitive(untilPass), "rounds" to JsonPrimitive(rounds)))

    suspend fun stopReview(id: Int): Reviews = post("conversations/$id/reviews/stop", "{}")

    suspend fun applyReview(reviewId: Int): Reviews = post("reviews/$reviewId/apply", "{}")

    suspend fun goals(id: Int): Goals = get("conversations/$id/goals")

    suspend fun startGoal(id: Int, goal: String, check: String, rounds: Int?): Goals =
        post("conversations/$id/goals", body("goal" to JsonPrimitive(goal), "check" to JsonPrimitive(check),
            "rounds" to JsonPrimitive(rounds)))

    suspend fun stopGoal(id: Int): Goals = post("conversations/$id/goals/stop", "{}")

    suspend fun workflowTemplates(): List<WorkflowTemplate> = get("workflow-templates")

    suspend fun workflows(id: Int): Workflows = get("conversations/$id/workflows")

    suspend fun startWorkflow(id: Int, template: String, task: String, check: String, rounds: Int?): Workflows =
        post("conversations/$id/workflows", body("template" to JsonPrimitive(template), "task" to JsonPrimitive(task),
            "check" to JsonPrimitive(check), "rounds" to JsonPrimitive(rounds)))

    suspend fun answerWorkflow(id: Int, approve: Boolean, note: String): Workflows =
        post("conversations/$id/workflows/answer", body("approve" to JsonPrimitive(approve), "note" to JsonPrimitive(note)))

    suspend fun stopWorkflow(id: Int): Workflows = post("conversations/$id/workflows/stop", "{}")

    // --- routines, live sessions, analytics, settings ---------------------------------------

    suspend fun routines(): Routines = get("routines")

    // --- workflows: ccc's automations (Icenux/ccc_TUI#435; older ccc: 404) -------------------------

    suspend fun pipelines(): List<Pipeline> = get("pipelines")

    /** Its runs, the newest first. */
    suspend fun pipelineRuns(name: String, limit: Int = 20): List<PipelineRun> =
        get("pipelines/$name/runs", mapOf("limit" to limit.toString()))

    /** One run with its nodes. */
    suspend fun pipelineRun(id: Int): PipelineRun = get("pipeline-runs/$id")

    /** Start it; inputs left out take their defaults. 403 unless ccc lets the app ([Pipeline.canRun]). */
    suspend fun runPipeline(name: String, inputs: Map<String, String> = emptyMap()): PipelineRun =
        post("pipelines/$name/run", body("inputs" to JsonObject(inputs.mapValues { JsonPrimitive(it.value) })))

    /** 409 when it has ended. */
    suspend fun stopPipelineRun(id: Int): PipelineRun = post("pipeline-runs/$id/stop", "{}")

    /** Approve or reject the step it waits at; 409 when none waits (answered elsewhere meanwhile). */
    suspend fun answerPipelineRun(id: Int, approve: Boolean, note: String = ""): PipelineRun =
        post("pipeline-runs/$id/answer", body("approve" to JsonPrimitive(approve), "note" to JsonPrimitive(note)))

    private fun routineBody(r: Routine): String = body(
        "conversation_id" to JsonPrimitive(r.conversationId), "name" to JsonPrimitive(r.name),
        "prompt" to JsonPrimitive(r.prompt), "kind" to JsonPrimitive(r.kind), "value" to JsonPrimitive(r.value),
        "fresh" to JsonPrimitive(r.fresh),
    )

    /** [routine]'s id is ignored: a new one. */
    suspend fun addRoutine(routine: Routine): Routines = post("routines", routineBody(routine))

    suspend fun editRoutine(routine: Routine): Routines = post("routines/${routine.id}", routineBody(routine))

    suspend fun deleteRoutine(id: Int): Routines = call(request("routines/$id").delete().build())

    suspend fun enableRoutine(id: Int, enabled: Boolean): Routines =
        post("routines/$id/enabled", body("enabled" to JsonPrimitive(enabled)))

    suspend fun runRoutine(id: Int): RoutineRun = post("routines/$id/run", "{}")

    // --- ccc's own notes (Markdown files on the computer, ccc #223) -------------------------------------

    /** The notes, the newest first, without text; [query] keeps those with it in the path or the text. */
    suspend fun notes(query: String = "", archived: Boolean = false): List<Note> =
        get("notes", (if (query.isBlank()) emptyMap() else mapOf("q" to query)) + archivedQuery(archived))

    /** [archived]: the notes' archive (ccc's archived-notes/) instead of the list. */
    private fun archivedQuery(archived: Boolean) = if (archived) mapOf("archived" to "1") else emptyMap()

    /** One note with its text and the `version` a change has to send back. */
    suspend fun note(path: String, archived: Boolean = false): Note = get("notes/item", mapOf("path" to path) + archivedQuery(archived))

    /** Into the notes' archive (out of the list, kept on the computer), or [archived] false back. */
    suspend fun archiveNote(path: String, archived: Boolean): Note =
        post("notes/archive", body("path" to JsonPrimitive(path), "archived" to JsonPrimitive(archived)))

    /** A new note; 409 when the path is taken (an existing note is never overwritten). */
    suspend fun createNote(path: String, content: String): Note =
        post("notes", body("path" to JsonPrimitive(path), "content" to JsonPrimitive(content)))

    /** Change a note read as [version]; 409 when it changed since, and nothing is written. */
    suspend fun updateNote(path: String, content: String, version: String): Note = post(
        "notes/item", body("path" to JsonPrimitive(path), "content" to JsonPrimitive(content), "version" to JsonPrimitive(version)))

    /** Rename a note, or move it to another folder ([to] is a path). */
    suspend fun renameNote(path: String, to: String): Note =
        post("notes/rename", body("path" to JsonPrimitive(path), "to" to JsonPrimitive(to)))

    /** Remove a note (the file moves to ccc's own folder on the computer, it is not erased). */
    suspend fun deleteNote(path: String, archived: Boolean = false) {
        call<Unit>(request("notes/item", mapOf("path" to path) + archivedQuery(archived)).delete().build())
    }

    // --- Claude Code subagents (the files in .claude/agents) ---------------------------------------

    /** The agents of [path]'s project and the user's; an empty [path] gives only the user's. */
    suspend fun subagents(path: String): List<Subagent> = get("agents", if (path.isEmpty()) emptyMap() else mapOf("path" to path))

    /**
     * The request for one agent. Its name is whatever the file says (a repository can hold an agent called
     * `../conversations/5`), so it never becomes part of a path as it is: scope and name are checked and each is
     * a path segment of its own, encoded.
     */
    private fun agentRequest(scope: String, name: String, path: String): Request.Builder {
        if (scope != Subagent.SCOPE_PROJECT && scope != Subagent.SCOPE_USER || !Subagent.addressable(name)) {
            throw ApiException(400, "The app cannot address the agent \"${name.take(40)}\": change it on the computer.")
        }
        val url = base.newBuilder().addPathSegment("agents").addPathSegment(scope).addPathSegment(name).apply {
            if (path.isNotEmpty()) addQueryParameter("path", path)
        }.build()
        return signed(url)
    }

    /** One agent with its prompt and the `version` a change has to send back. */
    suspend fun subagent(scope: String, name: String, path: String): Subagent =
        call(agentRequest(scope, name, path).get().build())

    private fun subagentFields(a: Subagent, path: String, vararg more: Pair<String, JsonElement>): String = body(
        "path" to JsonPrimitive(path), "description" to JsonPrimitive(a.description),
        "tools" to (a.tools?.let { tools -> JsonArray(tools.map { JsonPrimitive(it) }) } ?: JsonNull),
        "model" to JsonPrimitive(a.model), "prompt" to JsonPrimitive(a.prompt), *more,
    )

    /** A new agent file; never overwrites one. */
    suspend fun createSubagent(a: Subagent, path: String): Subagent =
        post("agents", subagentFields(a, path, "scope" to JsonPrimitive(a.scope), "name" to JsonPrimitive(a.name)))

    /** Changes description, tools, model and prompt of the agent; 409 when the file changed since [Subagent.version]. */
    suspend fun editSubagent(a: Subagent, path: String): Subagent =
        call(agentRequest(a.scope, a.name, "").post(subagentFields(a, path, "version" to JsonPrimitive(a.version)).toRequestBody(JSON)).build())

    suspend fun deleteSubagent(scope: String, name: String, path: String): SubagentRemoved =
        call(agentRequest(scope, name, path).delete().build())

    suspend fun subagentOptions(): SubagentOptions = get("agent-options")

    /**
     * The instructions of a new agent: an outline, or with [claude] written by Claude (which can take a minute, so
     * the wait is longer than for any other call).
     */
    suspend fun subagentPrompt(description: String, access: String, claude: Boolean): SubagentPrompt = call(
        request("agents/prompt").post(
            body("description" to JsonPrimitive(description), "access" to JsonPrimitive(access),
                "claude" to JsonPrimitive(claude)).toRequestBody(JSON)).build(),
        client.newBuilder().readTimeout(150, TimeUnit.SECONDS).build(),
    )

    suspend fun liveSessions(): List<LiveSession> = get("live-sessions")

    suspend fun promptLiveSession(sessionId: String, prompt: String) {
        post<Unit>("live-sessions/$sessionId/prompt", body("prompt" to JsonPrimitive(prompt)))
    }

    suspend fun analytics(year: Int?, month: Int?): Analytics =
        get("analytics", buildMap {
            year?.let { put("year", it.toString()) }
            month?.let { put("month", it.toString()) }
        })

    suspend fun archiveAnalytics() {
        post<Unit>("analytics/archive", "{}")
    }

    suspend fun settings(): CccSettings = get("settings")

    /** Only the keys given change (see /settings in ccc's API). */
    suspend fun changeSettings(changes: Map<String, JsonElement>): CccSettings =
        post("settings", json.encodeToString(JsonObject.serializer(), JsonObject(changes)))

    suspend fun settingsAction(action: String) {
        post<Unit>("settings/$action", "{}")
    }

    suspend fun savePromptPresets(presets: List<PromptPreset>): List<PromptPreset> =
        post("prompt-presets", body("presets" to JsonArray(presets.map {
            JsonObject(mapOf("name" to JsonPrimitive(it.name), "text" to JsonPrimitive(it.text),
                "send_now" to JsonPrimitive(it.sendNow)))
        })))

    suspend fun deleteLaunchPreset(name: String) {
        post<Unit>("launch-presets/delete", body("name" to JsonPrimitive(name)))
    }

    /** The conversation's terminal as it is on the screen; with [history] also that many lines scrolled away above it. */
    suspend fun terminal(id: Int, history: Int = 0): Terminal =
        // A query of its own: glued to the path, its "?" was encoded (%3F) and ccc answered 404.
        get("conversations/$id/terminal", if (history > 0) mapOf("history" to history.toString()) else emptyMap())

    /**
     * Text into the conversation's Claude Code as one paste (and Enter, unless [submit] is false).
     * [now]: Claude Code's own "send now" (Ctrl+X Ctrl+S) instead of Enter — Claude looks at it at once, where Enter while it
     * works only queues it until the turn ends. An older ccc ignores it and presses Enter.
     */
    suspend fun terminalPaste(id: Int, text: String, submit: Boolean, now: Boolean = false): Terminal =
        post("conversations/$id/terminal",
            body("paste" to JsonPrimitive(text), "submit" to JsonPrimitive(submit), "now" to JsonPrimitive(now)))

    /** tmux key names: Enter, Escape, Tab, BTab, Up, Down, Left, Right, C-c … */
    suspend fun terminalKeys(id: Int, keys: List<String>): Terminal =
        post("conversations/$id/terminal", body("keys" to JsonArray(keys.map { JsonPrimitive(it) })))

    /** A few characters as typed (an answer to a menu). */
    suspend fun terminalType(id: Int, text: String): Terminal = post("conversations/$id/terminal", body("type" to JsonPrimitive(text)))

    suspend fun permissions(): List<Permission> = get("permissions")

    /** [decision]: "allow", "always" (this tool in this conversation from now on) or "deny". */
    suspend fun decide(permissionId: Int, decision: String) {
        post<Unit>("permissions/$permissionId", json.encodeToString(DecisionBody.serializer(), DecisionBody(decision)))
    }

    /** The usage limits of an account (null: the default one), as Anthropic reports them; null when unknown. */
    suspend fun usage(account: String? = null): Usage? = get("usage", withAccount(emptyMap(), account))

    suspend fun projects(): List<String> = get("projects")

    suspend fun launchOptions(): LaunchOptions = get("launch-options")

    /** The Claude accounts a new conversation can run under (ccc #239; older ccc: 404). */
    suspend fun accounts(): Accounts = get("accounts")

    /** Connect ccc's status line in an account's Claude Code: its conversations then report their context (older ccc: 404). */
    suspend fun connectStatusline(account: String): StatuslineConnected =
        post("accounts/statusline", json.encodeToString(AccountBody.serializer(), AccountBody(account)))

    /** Where the app may start a conversation (ccc api roots; older ccc: 404). */
    suspend fun allowedFolders(): AllowedFolders = get("allowed-folders")

    /** The events stream: [ServerEvent.Connected] once open, then every change; ends when ccc closes it. */
    fun events(): Flow<ServerEvent> = channelFlow {
        val call = streamClient.newCall(request("events").get().build())
        // The reader blocks its thread in readUtf8Line(), where no cancellation reaches it: the one who stops
        // collecting has to close the connection from outside (awaitClose below), or the connection and the
        // thread stay until the read times out. A failure of the reader ends the flow with that error.
        launch(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw error(response.code, response.body.string())
                    send(ServerEvent.Connected)
                    val source = response.body.source()
                    val parser = SseParser()
                    while (true) {
                        ensureActive()
                        val line = source.readUtf8Line() ?: break
                        val event = parser.feed(line) ?: continue
                        if (event.event == "changed") {
                            send(ServerEvent.Changed(json.decodeFromString(Change.serializer(), event.data)))
                        }
                    }
                }
            } catch (e: IOException) {
                // The connection closed under the reader because nobody listens any more: that is the end
                // asked for, not an error of the stream (it would reach the one who cancelled as a failure).
                ensureActive()
                throw e
            }
            close()
        }
        awaitClose { call.cancel() }
    }

    private suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T =
        call(request(path, query).get().build())

    private suspend inline fun <reified T> post(path: String, body: String): T =
        call(request(path).post(body.toRequestBody(JSON)).build())

    private suspend inline fun <reified T> call(request: Request, client: OkHttpClient = this.client): T =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) throw error(response.code, body)
                if (T::class == Unit::class) {
                    Unit as T
                } else {
                    try {
                        json.decodeFromString<T>(body)
                    } catch (e: IllegalArgumentException) {
                        // A 200 that isn't ccc's JSON (a captive portal, a proxy, another web at that address) is an
                        // answer nobody can use, not a crash: callers catch IOException, a SerializationException isn't one.
                        throw ApiException(response.code, null).apply { initCause(e) }
                    }
                }
            }
        }

    private fun request(path: String, query: Map<String, String> = emptyMap()): Request.Builder {
        val url = base.newBuilder().addPathSegments(path).apply {
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        return signed(url)
    }

    /** A request to [url] with what every call but pairing carries: the token and the phone's language. */
    private fun signed(url: HttpUrl): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer $token").header("Accept-Language", phoneLanguage())

    /** The phone's language: ccc answers its texts (errors, labels, settings) in it, not in the computer's. */
    private fun phoneLanguage(): String = java.util.Locale.getDefault().toLanguageTag()

    private fun body(vararg fields: Pair<String, JsonElement>): String =
        json.encodeToString(JsonObject.serializer(), JsonObject(mapOf(*fields)))

    private fun error(code: Int, body: String): ApiException {
        val message = runCatching { json.decodeFromString(ErrorBody.serializer(), body).error }.getOrNull()
        // Only ccc's own refusal (its JSON error) means the token was revoked; a 401 from a proxy or another
        // service answering instead of ccc (Tailscale off, a captive portal) must not forget the pairing (#37).
        if (code == 401 && token.isNotEmpty() && message != null) onUnauthorized()
        return ApiException(code, message ?: "HTTP $code", fromCcc = message != null)
    }

    @Serializable
    private data class TextBody(val text: String)

    /** A message with pictures (#113): each base64, as ChatImages.encode makes them. */
    @Serializable
    private data class MessageBody(val text: String, val images: List<String>)

    @Serializable
    private data class DecisionBody(val decision: String)

    @Serializable
    private data class ErrorBody(val error: String)

    @Serializable
    private data class NameBody(val name: String?)

    @Serializable
    private data class AccountBody(val account: String)

    @Serializable
    private data class RenameBody(val old: String, val new: String)

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        // No redirect is followed: ccc's API sends none, and one would take the request (http is allowed inside a
        // private network) to wherever somebody in between points it.
        private val defaultClient = Cleartext.guard(OkHttpClient.Builder())
            .followRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        /** The API's base URL from what the user typed: https assumed, /api/v1 added. */
        fun baseUrl(server: String): HttpUrl? {
            var text = server.trim().trimEnd('/')
            if (text.isEmpty()) return null
            if (!text.contains("://")) text = "https://$text"
            if (!text.endsWith("/api/v1")) text += "/api/v1"
            return "$text/".toHttpUrlOrNull()
        }
    }
}
