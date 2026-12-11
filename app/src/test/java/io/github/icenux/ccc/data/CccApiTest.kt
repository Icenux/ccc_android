package io.github.icenux.ccc.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** CccApi against a small fake of ccc's API (the JDK's own HTTP server). */
class CccApiTest {
    private data class Seen(val method: String, val uri: String, val auth: String?, val body: String)

    private lateinit var server: HttpServer
    private val seen = CopyOnWriteArrayList<Seen>()
    private val answers = mutableMapOf<String, Pair<Int, String>>()
    /** Path to the Location its answer carries. */
    private val redirects = mutableMapOf<String, String>()

    /** Set: the events stream stays open after its first event (as ccc's does) until this is counted down. */
    private var holdEvents: CountDownLatch? = null

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/") { exchange -> handle(exchange) }
        server.start()
    }

    @After
    fun stop() {
        holdEvents?.countDown()
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readBytes().decodeToString()
        seen += Seen(exchange.requestMethod, exchange.requestURI.toString(), exchange.requestHeaders.getFirst("Authorization"), body)
        val path = exchange.requestURI.path.removePrefix("/api/v1/")
        if (path == "events") {
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write(": connected\n\nevent: changed\ndata: {\"conversations\": [3], \"removed\": [4]}\n\n".toByteArray())
                it.flush()
                holdEvents?.await(30, TimeUnit.SECONDS)
            }
            return
        }
        val (code, answer) = answers[path] ?: (404 to """{"error": "Not found."}""")
        redirects[path]?.let { exchange.responseHeaders.add("Location", it) }
        val bytes = answer.toByteArray()
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun api(token: String = "secret") = CccApi("http://127.0.0.1:${server.address.port}", token)

    @Test
    fun `plain http is taken only for a private or Tailscale address`() {
        // A kind of its own: the person is told to use https, not that the address is none.
        fun refused(server: String) = runCatching { CccApi(server, "secret") }.exceptionOrNull() is PlainHttpRefused
        assertTrue(refused("http://8.8.8.8:8737"))
        assertTrue(refused("http://git.example.com"))
        assertTrue(refused("http://git.example.ts.net.evil.example.com/api/v1"))
        assertTrue(refused("http://100.128.0.1:8737"))
        assertFalse(refused("http://100.64.0.7:8737"))
        assertFalse(refused("http://192.168.1.20:8737/api/v1"))
        assertFalse(refused("http://git.example.ts.net:8737"))
        assertFalse(refused("https://git.example.com"))
        // No scheme is https.
        assertFalse(refused("git.example.com"))
        // What is no address at all stays the plain kind.
        assertTrue(runCatching { CccApi(" ", "secret") }.exceptionOrNull().let { it is IllegalArgumentException && it !is PlainHttpRefused })
    }

    @Test
    fun `a redirect is an error and is not followed, so the token goes nowhere else`() = runBlocking {
        answers["status"] = 302 to ""
        redirects["status"] = "http://127.0.0.1:${server.address.port}/api/v1/elsewhere"
        answers["elsewhere"] = 200 to """{"version": "1.0.0", "language": "en", "daemon_running": true,
            "conversations": 0, "running": 0, "needs_approval": 0}"""
        var signedOut = false

        val error = runCatching { CccApi("http://127.0.0.1:${server.address.port}", "secret") { signedOut = true }.status() }
            .exceptionOrNull() as ApiException

        assertEquals(302, error.code)
        assertFalse(error.fromCcc)
        assertFalse(signedOut)
        assertEquals(listOf("/api/v1/status"), seen.map { it.uri })
    }

    @Test
    fun `reads live_busy and takes it as false from an older ccc`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "idle",
            "delivery_mode": "interactive", "live_busy": true},
            {"id": 2, "name": "docs", "path": "/d", "status": "idle", "delivery_mode": "interactive"}]"""

        val (shop, docs) = api().conversations()

        assertEquals(true, shop.liveBusy)
        assertEquals(false, docs.liveBusy)
    }

    @Test
    fun `moves a conversation to another account and says where it goes (ccc #416)`() = runBlocking {
        answers["conversations/7/account"] = 200 to """{"id": 7, "name": "shop", "path": "/p", "status": "running",
            "delivery_mode": "interactive", "account": "", "switch_to": "work"}"""

        val moved = api().moveToAccount(7, "work")

        assertEquals("POST", seen.last().method)
        assertEquals("/api/v1/conversations/7/account", seen.last().uri)
        assertEquals("""{"account":"work"}""", seen.last().body)
        assertEquals("work", moved.switchTo)
    }

    @Test
    fun `reads the account switch of a conversation, none from an older ccc`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "idle",
            "delivery_mode": "interactive", "switch_to": "work", "switch_account": false},
            {"id": 2, "name": "docs", "path": "/d", "status": "idle", "delivery_mode": "interactive"}]"""

        val (shop, docs) = api().conversations()

        assertEquals("work", shop.switchTo)
        assertEquals(false, shop.switchAccount)
        assertNull(docs.switchTo)
        assertNull(docs.switchAccount)
    }

    @Test
    fun `sets the switch at a limit of one queue, null as Settings say`() = runBlocking {
        answers["conversations/7/switches"] = 200 to """{"paused": false, "auto_continue": true, "switch_account": true, "tasks": []}"""

        val shown = api().setSwitchAccount(7, true)
        api().setSwitchAccount(7, null)

        assertEquals(true, shown.switchAccount)
        assertEquals(listOf("""{"switch_account":true}""", """{"switch_account":null}"""), seen.map { it.body })
        assertNull(Tasks().switchAccount)
    }

    @Test
    fun `reads switching at a limit from the settings, none from an older ccc`() = runBlocking {
        answers["settings"] = 200 to """{"language": "auto", "groups": "project", "switch_at_limit": true}"""
        assertEquals(true, api().settings().switchAtLimit)
        answers["settings"] = 200 to """{"language": "auto", "groups": "project"}"""
        assertNull(api().settings().switchAtLimit)
    }

    @Test
    fun `reads what this device may, the admin from an older ccc (ccc #364)`() = runBlocking {
        answers["me"] = 200 to """{"device": {"id": 3, "name": "Helper"}, "admin": false, "folders": ["/p"],
            "conversations": [7], "accounts": [""], "can_create": false}"""
        val me = api().me()
        assertEquals(Me(MeDevice(3, "Helper"), admin = false, folders = listOf("/p"), conversations = listOf(7),
            accounts = listOf(""), canCreate = false), me)
        assertTrue(Me().admin && Me().canCreate)
    }

    @Test
    fun `reads the workflows and their runs`() = runBlocking {
        answers["pipelines"] = 200 to """[{"name": "digest", "title": "Morning digest", "steps": "ask (approval) → say (notify)",
            "triggers": ["manually"], "enabled": true, "inputs": [{"name": "topic", "default": "ccc", "description": ""}],
            "last_run": {"id": 3, "pipeline": "digest", "status": "running", "status_label": "running", "waiting_node": "ask"},
            "can_run": true}]"""
        answers["pipelines/digest/runs"] = 200 to """[{"id": 3, "pipeline": "digest", "status": "running"}]"""
        answers["pipeline-runs/3"] = 200 to """{"id": 3, "pipeline": "digest", "status": "running", "input": {"topic": "ccc"},
            "waiting_node": "ask", "nodes": [{"id": "ask", "type": "approval", "status": "waiting", "status_label": "waits for you"},
            {"id": "say", "type": "notify"}]}"""

        val digest = api().pipelines().single()
        val runs = api().pipelineRuns("digest", limit = 5)
        val run = api().pipelineRun(3)

        assertEquals(listOf(PipelineInput("topic", "ccc")), digest.inputs)
        assertEquals("ask", digest.lastRun?.waitingNode)
        assertTrue(digest.canRun)
        assertEquals("/api/v1/pipelines/digest/runs?limit=5", seen[1].uri)
        assertEquals(3, runs.single().id)
        assertEquals(mapOf("topic" to "ccc"), run.input)
        assertEquals(listOf("waiting", "pending"), run.nodes.map { it.status })
    }

    @Test
    fun `starts, answers and stops a workflow run`() = runBlocking {
        answers["pipelines/digest/run"] = 201 to """{"id": 4, "pipeline": "digest", "status": "queued"}"""
        answers["pipeline-runs/4/answer"] = 200 to """{"id": 4, "status": "running"}"""
        answers["pipeline-runs/4/stop"] = 200 to """{"id": 4, "status": "stopped", "finished": true}"""

        assertEquals(4, api().runPipeline("digest", mapOf("topic" to "x")).id)
        api().answerPipelineRun(4, approve = false, note = "not now")
        assertTrue(api().stopPipelineRun(4).finished)

        assertEquals(listOf("/api/v1/pipelines/digest/run", "/api/v1/pipeline-runs/4/answer", "/api/v1/pipeline-runs/4/stop"),
            seen.map { it.uri })
        assertEquals(listOf("""{"inputs":{"topic":"x"}}""", """{"approve":false,"note":"not now"}""", "{}"), seen.map { it.body })
    }

    @Test
    fun `reads the account and its colour, none from an older ccc`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "idle",
            "delivery_mode": "interactive", "model": "Opus 4.7", "account": "work", "account_color": "#5f87ff"},
            {"id": 2, "name": "docs", "path": "/d", "status": "idle", "delivery_mode": "interactive"}]"""

        val (shop, docs) = api().conversations()

        assertEquals("work", shop.account)
        assertEquals(0xFF5F87FF.toInt(), shop.accountArgb)
        assertEquals("", docs.account)
        assertNull(docs.accountArgb)
        assertNull(argbOf("blue"))
    }

    @Test
    fun `reads the git state and the context fill of a conversation`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "idle",
            "delivery_mode": "interactive", "context": {"percent": 93.4, "tokens": 186800, "window": 200000},
            "git": {"branch": "feature-x", "added": 12, "removed": 3, "ahead": 2, "behind": 0}},
            {"id": 2, "name": "docs", "path": "/d", "status": "idle", "delivery_mode": "headless",
            "context": null, "git": null}]"""

        val (shop, docs) = api().conversations()

        assertEquals("feature-x +12−3 ↑2", shop.git?.text)
        assertNull(docs.git)
        assertEquals("93 %", shop.context?.text)
        assertEquals("187k / 200k", shop.context?.sizes)
        assertEquals("danger", shop.context?.level)
        assertNull(docs.context)  // a ccc that does not report it (yet)
    }

    @Test
    fun `context level is warn over 80 percent and danger over 90`() {
        assertEquals("", ContextFill(80.0).level)
        assertEquals("warn", ContextFill(80.5).level)
        assertEquals("warn", ContextFill(90.0).level)
        assertEquals("danger", ContextFill(90.1).level)
        assertEquals("", ContextFill(42.0, 84_000).sizes)  // no window: no sizes
    }

    @Test
    fun `reads the latest goal loop of a conversation for the Dashboard`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "running",
            "delivery_mode": "interactive", "goal": {"id": 7, "status": "running", "status_label": "running",
            "phase_label": "Claude works on round 3", "round": 3, "max_rounds": 5, "finished_at": null}},
            {"id": 2, "name": "docs", "path": "/d", "status": "idle", "delivery_mode": "headless", "goal": null},
            {"id": 3, "name": "api", "path": "/a", "status": "idle", "delivery_mode": "headless",
            "goal": {"id": 8, "status": "passed", "status_label": "met", "phase_label": "", "round": 2, "max_rounds": 5}}]"""

        val (shop, docs, api) = api().conversations()

        assertEquals(true, shop.goal?.running)
        assertEquals("◎", shop.goal?.icon)
        assertEquals("Claude works on round 3", shop.goal?.phaseLabel)
        assertEquals(3, shop.goal?.round)
        assertEquals(5, shop.goal?.maxRounds)
        assertNull(docs.goal)
        assertEquals("✅", api.goal?.icon)
        assertEquals("met", api.goal?.statusLabel)
    }

    @Test
    fun `reads the update a new ccc version brings and applies it`() = runBlocking {
        answers["status"] = 200 to """{"version": "0.1.0", "language": "en", "daemon_running": true, "conversations": 1,
            "running": 0, "needs_approval": 0, "android_build": 7,
            "update": {"available": true, "behind": 2, "remote_head": "abc1234", "commits": ["abc1234 one", "def5678 two"],
            "android": true, "error": null, "checked_at": "2026-10-30T12:00:00", "can_apply": false,
            "reason": "A task is running (shop)"}}"""
        val status = api().status()
        // "android_build" and "android" are what an older ccc still sends: nothing reads them, nothing breaks on them.
        assertEquals(2, status.update?.behind)
        assertEquals("A task is running (shop)", status.update?.reason)
        assertEquals(false, status.update?.canApply)
        // An older ccc says nothing of an install.
        assertNull(status.update?.installing)
        assertNull(status.update?.installError)
        assertEquals(status.update, status.shownUpdate)

        answers["status"] = 200 to """{"version": "0.8.1", "language": "en", "daemon_running": true, "conversations": 1,
            "running": 0, "needs_approval": 0, "update": {"available": true, "version": "0.9.0", "installed": "0.8.1",
            "can_apply": true, "installing": "0.9.0", "install_error": null}}"""
        assertEquals("0.9.0", api().status().update?.installing)
        answers["status"] = 200 to """{"version": "0.9.0", "language": "en", "daemon_running": true, "conversations": 1,
            "running": 0, "needs_approval": 0, "update": {"available": false, "version": null, "installed": "0.9.0",
            "installing": null, "install_error": "Installing ccc 0.9.1 failed (exit code 1) — see update.log; ccc was not updated."}}"""
        val failed = api().status()
        assertNull(failed.update?.installing)
        // Nothing on offer any more, yet the banner still has something to tell.
        assertNull(failed.pendingUpdate)
        assertEquals("Installing ccc 0.9.1 failed (exit code 1) — see update.log; ccc was not updated.", failed.shownUpdate?.installError)
        assertNull(failed.copy(update = UpdateInfo()).shownUpdate)

        answers["update"] = 200 to """{"ok": true, "message": "Updated to abc1234 — ccc is restarting."}"""
        assertEquals("Updated to abc1234 — ccc is restarting.", api().applyUpdate().message)
        assertEquals("POST", seen.last().method)
    }

    @Test
    fun `knows when ccc must be restarted after an upgrade and restarts it`() = runBlocking {
        answers["status"] = 200 to """{"version": "0.1.3", "language": "en", "daemon_running": true, "conversations": 1,
            "running": 0, "needs_approval": 0, "restart_needed": true}"""
        assertEquals(true, api().status().restartNeeded)
        // an older ccc says nothing about it
        answers["status"] = 200 to """{"version": "0.1.2", "language": "en", "daemon_running": true, "conversations": 1,
            "running": 0, "needs_approval": 0}"""
        assertEquals(false, api().status().restartNeeded)

        answers["restart"] = 200 to """{"ok": true, "message": "ccc is restarting."}"""
        assertEquals("ccc is restarting.", api().restart().message)
        assertEquals("POST", seen.last().method)
    }

    @Test
    fun `reads the list with the token`() = runBlocking {
        answers["conversations"] = 200 to """[{"id": 1, "name": "shop", "path": "/p", "status": "blocked_error",
            "delivery_mode": "interactive", "pending": 2, "needs_approval": true, "last_error": "boom",
            "group": {"key": "own:Release", "title": "Release"}, "something_new": 1}]"""

        val list = api().conversations()

        assertEquals("Bearer secret", seen.single().auth)
        assertEquals(1, list.size)
        assertEquals(ConversationStatus.BLOCKED_ERROR, list[0].state)
        assertEquals(2, list[0].pending)
        assertEquals("Release", list[0].group?.title)
    }

    @Test
    fun `pairing trades the code for a token without sending one`() = runBlocking {
        answers["pair"] = 201 to """{"token": "t0k", "device_id": 4, "name": "Pixel", "version": "0.1.0"}"""

        val paired = CccApi("http://127.0.0.1:${server.address.port}").pair("one-time", "Pixel")

        assertEquals("t0k", paired.token)
        assertEquals(4, paired.deviceId)
        assertNull(seen.single().auth)
        assertEquals("POST", seen.single().method)
        assertTrue(seen.single().body.contains("\"code\":\"one-time\""))
    }

    @Test
    fun `a wrong pairing code is an error with ccc's own text`() = runBlocking {
        answers["pair"] = 401 to """{"error": "The pairing code is wrong, used or has run out."}"""
        try {
            CccApi("http://127.0.0.1:${server.address.port}").pair("nope", "Pixel")
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
        }
    }

    @Test
    fun `a refused token is reported as signed out, a wrong pairing code is not`() = runBlocking {
        answers["status"] = 401 to """{"error": "Missing or wrong token."}"""
        answers["pair"] = 401 to """{"error": "The pairing code is wrong, used or has run out."}"""
        var refused = 0
        val base = "http://127.0.0.1:${server.address.port}"
        try {
            CccApi(base, "revoked", onUnauthorized = { refused++ }).status()
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
        }
        assertEquals(1, refused)
        try {
            CccApi(base, onUnauthorized = { refused++ }).pair("nope", "Pixel")
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
        }
        assertEquals(1, refused)
    }

    @Test
    fun `lists the devices and signs one out`() = runBlocking {
        answers["devices"] = 200 to """{"devices": [{"id": 1, "name": "Pixel", "last_seen_at": "2026-10-30T12:00:00",
            "last_ip": "100.64.0.7", "current": true}, {"id": 2, "name": "Tablet", "created_at": "2026-10-29T08:00:00"}]}"""
        answers["devices/2"] = 200 to """{"ok": true}"""

        val devices = api().devices()
        api().removeDevice(2)

        assertEquals(listOf("Pixel", "Tablet"), devices.map { it.name })
        assertTrue(devices[0].current)
        assertEquals(false, devices[1].current)
        assertNull(devices[1].lastSeenAt)
        assertEquals("DELETE", seen.last().method)
    }

    @Test
    fun `messages ask for what is new`() = runBlocking {
        answers["conversations/7/messages"] = 200 to """{"total": 3, "messages": [
            {"index": 2, "kind": "assistant_text", "text": "Done", "time": "2026-10-21T10:00:00+00:00"}]}"""

        val messages = api().messages(7, after = 1)

        assertEquals("/api/v1/conversations/7/messages?after=1&limit=100", seen.single().uri)
        assertEquals(listOf("Done"), messages.messages.map { it.text })
    }

    @Test
    fun `send and decide post JSON`() = runBlocking {
        answers["conversations/7/messages"] = 201 to """{"id": 9, "text": "go on"}"""
        answers["permissions/5"] = 200 to """{"id": 5, "decision": "always"}"""

        api().send(7, "go on")
        api().decide(5, "always")

        assertEquals(listOf("POST", "POST"), seen.map { it.method })
        assertEquals("""{"text":"go on"}""", seen[0].body)
        assertEquals("""{"decision":"always"}""", seen[1].body)
    }

    @Test
    fun `a message with images carries them, and a picture comes back as it is (#113)`() = runBlocking {
        answers["conversations/7/messages"] = 201 to """{"id": 9, "text": "look"}"""
        answers["conversations/7/images/ab.png"] = 200 to "PNGDATA"

        api().send(7, "look", listOf("aGk="))
        val picture = api().bytes("conversations/7/images/ab.png")

        assertEquals("""{"text":"look","images":["aGk="]}""", seen[0].body)
        assertEquals("PNGDATA", String(picture))
        assertTrue(Message(0, "human", "x").images == 0)  // an older ccc says nothing of pictures
    }

    @Test
    fun `an error carries ccc's message and code`() = runBlocking {
        answers["status"] = 401 to """{"error": "Missing or wrong API token."}"""
        try {
            api("wrong").status()
            fail("no error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
            assertEquals("Missing or wrong API token.", e.message)
            assertTrue(e.fromCcc)
        }
    }

    @Test
    fun `an answer that is not ccc's JSON is an error, not a crash`() = runBlocking {
        val portal = "<html><body>Sign in to the network</body></html>"
        answers["status"] = 200 to portal
        answers["agents/prompt"] = 200 to portal
        answers["conversations"] = 200 to """{"not": "a list"}"""
        val calls: List<suspend () -> Any> = listOf(
            { api().status() }, { api().subagentPrompt("Checks texts", "read", claude = false) }, { api().conversations() },
        )
        for (call in calls) {
            try {
                call()
                fail("no error")
            } catch (e: ApiException) {
                assertEquals(200, e.code)
                assertFalse(e.fromCcc)
                assertNull(e.message)
            }
        }
    }

    @Test
    fun `the terminal's history is asked for in the query`() = runBlocking {
        answers["conversations/3/terminal"] = 200 to """{"screen": "$ ls"}"""

        api().terminal(3)
        api().terminal(3, history = 500)

        assertEquals(listOf("/api/v1/conversations/3/terminal", "/api/v1/conversations/3/terminal?history=500"), seen.map { it.uri })
    }

    @Test
    fun `a 401 that is not ccc's own does not sign the phone out`() = runBlocking {
        answers["status"] = 401 to "<html>Unauthorized</html>"
        var signedOut = false
        val client = CccApi("http://127.0.0.1:${server.address.port}", "tok", onUnauthorized = { signedOut = true })
        try {
            client.status()
            fail("no error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
            assertFalse(e.fromCcc)
        }
        assertFalse(signedOut)
    }

    @Test
    fun `reads the limits as Anthropic lists them, and the credits`() = runBlocking {
        answers["usage"] = 200 to """{"account": "", "plan": "max", "tier": "default_claude_max_20x",
            "five_hour": null, "seven_day": {"percent": 100.0, "resets_at": "2026-01-05T10:00:00+00:00"}, "per_model": [],
            "limits": [
              {"kind": "session", "percent": 12.5, "resets_at": null, "active": false, "severity": "", "model": null},
              {"kind": "weekly_all", "percent": 100.0, "resets_at": "2026-01-05T10:00:00+00:00", "active": true,
               "severity": "critical", "model": null},
              {"kind": "weekly_scoped", "percent": 31.0, "resets_at": "2026-01-05T10:00:00+00:00", "active": true,
               "severity": "", "model": "Opus"}],
            "credits": true}"""

        val usage = api().usage()!!

        assertEquals("default_claude_max_20x", usage.tier)
        assertTrue(usage.credits)
        assertEquals(listOf("weekly_all", "weekly_scoped"), usage.applying.map { it.kind })
        assertEquals(LimitUsage("weekly_scoped", 31.0, "2026-01-05T10:00:00+00:00", model = "Opus"), usage.limits[2])
        assertEquals("critical", usage.applying(LimitUsage.WEEKLY)?.severity)
        assertNull(usage.applying(LimitUsage.SESSION))
        assertEquals(listOf("session", "weekly_all", "weekly_scoped"), usage.shown.map { it.kind })  // all shown (#109)
    }

    @Test
    fun `an older ccc sends only the windows of the usage`() = runBlocking {
        answers["usage"] = 200 to """{"five_hour": {"percent": 40.0, "resets_at": null}, "seven_day": null, "per_model": []}"""

        val usage = api().usage()!!

        assertFalse(usage.credits)
        assertEquals(listOf(LimitUsage("session", 40.0)), usage.applying)
        assertEquals(usage.applying, usage.shown)
    }

    @Test
    fun `unknown usage is null`() = runBlocking {
        answers["usage"] = 200 to "null"
        assertNull(api().usage())
    }

    @Test
    fun `the events stream says connected, then what changed`() = runBlocking {
        val events = api().events().take(2).toList()
        assertEquals(ServerEvent.Connected, events[0])
        assertEquals(ServerEvent.Changed(Change(listOf(3), listOf(4))), events[1])
    }

    @Test
    fun `the events stream lets go of its connection as soon as nobody listens`() = runBlocking {
        holdEvents = CountDownLatch(1)
        val changed = CompletableDeferred<Unit>()
        val listening = launch { api().events().collect { if (it is ServerEvent.Changed) changed.complete(Unit) } }
        withTimeout(10_000) { changed.await() }

        // The reader waits for the next line of a stream that stays open: only closing the connection ends it
        // (it used to stay, with its thread, for the 45 s of the read timeout).
        withTimeout(5_000) { listening.cancelAndJoin() }
    }

    @Test
    fun `a refused events stream is an error`() = runBlocking {
        server.removeContext("/api/v1/")
        server.createContext("/api/v1/") { exchange ->
            val bytes = """{"error": "Missing or wrong API token."}""".toByteArray()
            exchange.sendResponseHeaders(401, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        try {
            api().events().first()
            fail("no error")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
        }
    }

    @Test
    fun `the address as typed`() {
        assertEquals("https://pc.tail.ts.net/api/v1/", CccApi.baseUrl("pc.tail.ts.net").toString())
        assertEquals("https://pc.tail.ts.net/api/v1/", CccApi.baseUrl(" https://pc.tail.ts.net/ ").toString())
        assertEquals("http://10.0.2.2:8737/api/v1/", CccApi.baseUrl("http://10.0.2.2:8737/api/v1").toString())
        assertNull(CccApi.baseUrl(""))
        assertTrue(CccApi.baseUrl("not an address") == null)
    }

    // --- Claude Code agents (the files in .claude/agents) -----------------------------------------------

    @Test
    fun `lists the agents of a folder with the folder as the query and none for the user's own`() = runBlocking {
        answers["agents"] = 200 to """[{"name": "reviewer", "description": "Reviews", "scope": "project", "tools": ["Read", "Grep"],
            "model": "haiku", "problem": "", "overridden": false, "file": "reviewer.md"},
            {"name": "bad", "description": "", "scope": "user", "tools": null, "model": "", "problem": "no description",
            "overridden": false, "file": "bad.md"}]"""

        val (reviewer, bad) = api().subagents("/p")
        api().subagents("")

        assertEquals(listOf("Read", "Grep"), reviewer.tools)
        assertNull(bad.tools)  // null: every tool
        assertEquals("no description", bad.problem)
        assertEquals("/api/v1/agents?path=%2Fp", seen[0].uri)
        assertEquals("/api/v1/agents", seen[1].uri)
    }

    @Test
    fun `opens one agent whole and changes it with the version it was opened with`() = runBlocking {
        answers["agents/project/reviewer"] = 200 to """{"name": "reviewer", "description": "Reviews", "scope": "project",
            "tools": ["Read"], "model": "haiku", "prompt": "You review.", "version": "12-34"}"""
        val agent = api().subagent("project", "reviewer", "/p")
        assertEquals("You review.", agent.prompt)

        api().editSubagent(agent.copy(description = "New", tools = null, model = "", prompt = "Changed"), "/p")

        val change = seen.last()
        assertEquals("POST", change.method)
        assertEquals("/api/v1/agents/project/reviewer", change.uri)
        for (part in listOf(""""version":"12-34"""", """"tools":null""", """"description":"New"""", """"path":"/p"""", """"prompt":"Changed"""")) {
            assertTrue("$part in ${change.body}", change.body.replace(" ", "").contains(part.replace(" ", "")))
        }
    }

    @Test
    fun `creates an agent with its tools as a list and removes one with a DELETE`() = runBlocking {
        answers["agents"] = 201 to """{"name": "checker", "scope": "project", "new_folder": true, "version": "1-2"}"""
        answers["agents/project/checker"] = 200 to """{"removed": "checker"}"""

        val made = api().createSubagent(Subagent("checker", "Checks", "project", listOf("Read", "Grep"), "haiku", prompt = "You check."), "/p")
        val removed = api().deleteSubagent("project", "checker", "/p")

        assertTrue(made.newFolder)
        val body = seen[0].body.replace(" ", "")
        assertTrue(body, body.contains(""""scope":"project"""") && body.contains(""""name":"checker"""") && body.contains(""""tools":["Read","Grep"]"""))
        assertEquals("checker", removed.removed)
        assertEquals("DELETE", seen[1].method)
        assertEquals("/api/v1/agents/project/checker?path=%2Fp", seen[1].uri)
    }

    @Test
    fun `reads the templates and the wizard's choices and the prompt ccc writes`() = runBlocking {
        answers["agent-options"] = 200 to """{"templates": [{"key": "test-runner", "title": "Test runner", "description": "Runs tests",
            "tools": ["Bash"], "model": "haiku", "prompt": "You run tests."}],
            "access": [{"key": "read", "label": "Only read", "tools": ["Read", "Grep", "Glob"]}],
            "effort": [{"key": "fast", "label": "Fast", "model": "haiku"}], "models": ["", "sonnet"],
            "default_access": "read", "default_effort": "balanced"}"""
        answers["agents/prompt"] = 200 to """{"prompt": "You check.", "by": "claude"}"""

        val options = api().subagentOptions()
        val prompt = api().subagentPrompt("Checks texts", "read", claude = true)

        assertEquals("test-runner", options.templates.single().key)
        assertEquals(listOf("Read", "Grep", "Glob"), options.access.single().tools)
        assertEquals("balanced", options.defaultEffort)
        assertEquals("claude", prompt.by)
        assertTrue(seen.last().body.replace(" ", "").contains(""""claude":true"""))
    }

    @Test
    fun `a refusal of a change reaches the user as ccc's own message`() = runBlocking {
        answers["agents"] = 403 to """{"error": "This device may not do that: it is operate, this needs admin."}"""
        try {
            api().createSubagent(Subagent("x", "d", "user", null, "", prompt = "p"), "")
            fail("expected an ApiException")
        } catch (e: ApiException) {
            assertEquals(403, e.code)
            assertTrue(e.message!!.contains("needs admin"))
        }
    }

    @Test
    fun `an agent name from a file never reaches a path as it is`() = runBlocking {
        answers["agents/project/reviewer"] = 200 to """{"name": "reviewer", "scope": "project", "prompt": "p", "version": "1-1"}"""
        val evil = listOf("../conversations/5", "..", ".", "a/b", "a%2Fb", "a b", "", "-x", "x".repeat(65), "..%2F..")
        for (name in evil) {
            for (call in listOf<suspend () -> Any>(
                { api().subagent("project", name, "/p") },
                { api().deleteSubagent("project", name, "/p") },
                { api().editSubagent(Subagent(name, "d", "project", null, "", prompt = "p", version = "1-1"), "/p") },
            )) {
                try {
                    call()
                    fail("expected a refusal for '$name'")
                } catch (e: ApiException) {
                    assertEquals(400, e.code)
                }
            }
        }
        try {
            api().subagent("../../x", "reviewer", "/p")
            fail("expected a refusal for the scope")
        } catch (e: ApiException) {
            assertEquals(400, e.code)
        }
        assertTrue("nothing was sent: $seen", seen.isEmpty())
        assertEquals("reviewer", api().subagent("project", "reviewer", "/p").name)  // a plain name still works
        assertEquals("/api/v1/agents/project/reviewer?path=%2Fp", seen.single().uri)
        assertTrue(Subagent.addressable("code-reviewer") && Subagent.addressable("a.b_c-1") && !Subagent.addressable("a/b"))
    }

    @Test
    fun `reads the overview of a conversation and falls back for what an older ccc leaves out`() = runBlocking {
        answers["conversations/3/overview"] = 200 to """{
            "now": {"state": "working", "state_label": "Working", "pending": 2,
                    "last_event": {"kind": "tool_call", "text": "Edit a.py", "time": "2026-11-09T10:30:00"},
                    "context": {"percent": 41.5, "tokens": 83000, "window": 200000}},
            "changes": {"branch": "main", "added": 5, "removed": 1, "ahead": 1, "behind": null,
                        "files": [{"path": "a.py", "status": "modified", "added": 5, "removed": 1},
                                  {"path": "b.bin", "status": "modified", "added": null, "removed": null},
                                  {"path": "c.py", "status": "new"}], "truncated": false},
            "usage": {"total": 123456, "today": 789, "days": [{"day": "2026-11-09", "tokens": 789}],
                      "models": [{"model": "opus", "tokens": 789}]},
            "errors": {"current": "boom", "count": 1, "last_days": 7,
                       "recent": [{"id": 9, "time": "2026-11-08T09:00:00", "status": "error", "text": "boom"}]},
            "something_new": true}"""
        val overview = api().overview(3)
        assertEquals("working", overview.now.state)
        assertEquals(2, overview.now.pending)
        assertEquals("Edit a.py", overview.now.lastEvent?.text)
        assertEquals(41.5, overview.now.context?.percent ?: 0.0, 0.01)
        assertEquals(listOf("a.py", "b.bin", "c.py"), overview.changes?.files?.map { it.path })
        assertNull(overview.changes?.files?.get(1)?.added)
        assertEquals(123456L, overview.usage.total)
        assertEquals("boom", overview.errors.current)

        answers["conversations/4/overview"] = 200 to """{"changes": null}"""
        val bare = api().overview(4)
        assertEquals("idle", bare.now.state)
        assertNull(bare.changes)
        assertTrue(bare.errors.recent.isEmpty())
    }

    @Test
    fun `shows a time today as the clock and an older one with its date`() {
        val today = java.time.LocalDate.of(2026, 11, 9)
        assertEquals("10:30", overviewTime("2026-11-09T10:30:00", today))
        assertEquals("08.11. 09:05", overviewTime("2026-11-08T09:05:00", today))
        assertEquals("–", overviewTime(null, today))
        assertEquals("–", overviewTime("yesterday", today))
    }

    @Test
    fun `a time with an offset, as ccc sends it, is shown in the phone's zone`() {
        val today = java.time.LocalDate.of(2026, 11, 9)
        val prague = java.time.ZoneId.of("Europe/Prague")
        assertEquals("11:30", overviewTime("2026-11-09T10:30:00+00:00", today, prague))
        assertEquals("11:30", overviewTime("2026-11-09T10:30:00.123456+00:00", today, prague))
        assertEquals("10:30", overviewTime("2026-11-09T10:30:00Z", today, java.time.ZoneOffset.UTC))
        assertEquals("08.11. 22:30", overviewTime("2026-11-09T00:30:00+02:00", today, java.time.ZoneOffset.UTC))
        assertEquals("10:30", overviewTime("2026-11-09T10:30:00", today, prague))
    }

    @Test
    fun `lists, reads and searches notes with the path in the query`() = runBlocking {
        answers["notes"] = 200 to """[{"path": "ideas/api.md", "title": "API", "size": 12, "modified": "2026-11-25T18:21:00+01:00", "version": "12-1"}]"""
        answers["notes/item"] = 200 to """{"path": "ideas/api.md", "title": "API", "size": 12, "modified": "2026-11-25T18:21:00+01:00",
            "version": "12-1", "content": "# API\nplan\n"}"""

        val listed = api().notes("api pl")
        val one = api().note("ideas/api.md")

        assertEquals("ideas/api.md", listed.single().path)
        assertEquals("", listed.single().content)  // the list has no text
        assertEquals("# API\nplan\n", one.content)
        assertEquals("12-1", one.version)
        assertEquals("/api/v1/notes?q=api%20pl", seen[0].uri)
        assertEquals("/api/v1/notes/item?path=ideas%2Fapi.md", seen[1].uri)
    }

    @Test
    fun `a note change sends the version and a stale one is refused with 409`() = runBlocking {
        answers["notes/item"] = 409 to """{"error": "The note changed since you opened it."}"""

        try {
            api().updateNote("a.md", "new", "5-1")
            fail("expected a 409")
        } catch (e: ApiException) {
            assertEquals(409, e.code)
            assertEquals("The note changed since you opened it.", e.message)
        }

        assertEquals("POST", seen.single().method)
        assertTrue(seen.single().body.contains(""""version":"5-1""""))
        assertTrue(seen.single().body.contains(""""path":"a.md""""))
    }

    @Test
    fun `creates, renames and deletes a note`() = runBlocking {
        answers["notes"] = 201 to """{"path": "a.md", "title": "a", "version": "0-1", "content": ""}"""
        answers["notes/rename"] = 200 to """{"path": "work/b.md", "title": "b", "version": "0-1", "content": ""}"""
        answers["notes/item"] = 200 to """{"ok": true}"""

        assertEquals("a.md", api().createNote("a.md", "").path)
        assertEquals("work/b.md", api().renameNote("a.md", "work/b.md").path)
        api().deleteNote("work/b.md")

        assertEquals(listOf("POST /api/v1/notes", "POST /api/v1/notes/rename", "DELETE /api/v1/notes/item?path=work%2Fb.md"),
            seen.map { "${it.method} ${it.uri}" })
        assertTrue(seen[1].body.contains(""""to":"work/b.md""""))
    }

    @Test
    fun `a name typed for a note gets the extension and the conflict copy a number`() {
        assertEquals("ideas/api.md", Note.pathOf(" ideas/api "))
        assertEquals("a.MD", Note.pathOf("a.MD"))  // already has it: left as typed
        assertEquals("a.md", Note.pathOf("/a/"))
        assertEquals("", Note.pathOf("  "))
        assertEquals("a/b (conflict).md", Note.conflictPath("a/b.md", 1))
        assertEquals("a/b (conflict 3).md", Note.conflictPath("a/b.md", 3))
        assertTrue(Note("x").isNew)
        assertFalse(Note("x", version = "1-2").isNew)
    }
}
