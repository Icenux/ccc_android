package io.github.icenux.ccc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertsTest {
    private val bash = Permission(5, 1, "Bash", conversation = "shop-api")
    private val error = Waiting(3, "data-pipeline", "error", "error")
    private val approvalWaiting = Waiting(1, "shop-api", "approval", "waits for approval")

    @Test
    fun `new approvals and conversations that need you are shown once`() {
        val first = Alerts.changes(listOf(bash), listOf(approvalWaiting, error), emptySet())
        assertEquals(listOf(Alert.Approval(bash), Alert.NeedsYou(error)), first.show)
        assertEquals(emptySet<String>(), first.gone)

        val again = Alerts.changes(listOf(bash), listOf(approvalWaiting, error), first.show.map { it.key }.toSet())
        assertEquals(emptyList<Alert>(), again.show)
    }

    @Test
    fun `an answered approval or a fixed conversation goes away`() {
        val shown = setOf("p:5", "w:3:error")
        val after = Alerts.changes(emptyList(), emptyList(), shown)
        assertEquals(shown, after.gone)
        // Needs you again later: shown again, since it was taken away.
        assertEquals(listOf(Alert.NeedsYou(error)), Alerts.changes(emptyList(), listOf(error), emptySet()).show)
    }

    @Test
    fun `a question in a terminal is told once, the next one again, and goes when it is answered`() {
        fun question(text: String) = Alert.Question(4, "shop-api", TerminalPrompt(text,
            listOf(PromptOption(1, "Yes", true), PromptOption(2, "No", false))))
        val first = Alerts.changes(emptyList(), emptyList(), emptySet(), questions = listOf(question("Run the tests?")))
        assertEquals(listOf<Alert>(question("Run the tests?")), first.show)
        val shown = first.show.map { it.key }.toSet()
        // The same question still on the screen (also when the ❯ moved): nothing new.
        val moved = Alert.Question(4, "shop-api", TerminalPrompt("Run the tests?",
            listOf(PromptOption(1, "Yes", false), PromptOption(2, "No", true))))
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), shown, questions = listOf(moved)).show)
        // Another question of the same conversation: the first goes, this one is told.
        val next = Alerts.changes(emptyList(), emptyList(), shown, questions = listOf(question("Commit it?")))
        assertEquals(listOf<Alert>(question("Commit it?")), next.show)
        assertEquals(shown, next.gone)
        // Answered: taken away.
        assertEquals(shown, Alerts.changes(emptyList(), emptyList(), shown).gone)
        // It goes with the approvals in the settings.
        assertEquals(emptyList<Alert>(),
            Alerts.changes(emptyList(), emptyList(), emptySet(), kinds = setOf(AlertKind.DONE), questions = listOf(question("Run?"))).show)
    }

    @Test
    fun `a new ccc version is told once, and again for the next one`() {
        val update = UpdateInfo(available = true, behind = 3, remoteHead = "a1b2c3d")
        val first = Alerts.changes(emptyList(), emptyList(), emptySet(), update)
        assertEquals(listOf(Alert.Update(null, "a1b2c3d")), first.show)
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), first.show.map { it.key }.toSet(), update).show)
        val next = update.copy(remoteHead = "e4f5a6b", behind = 4)
        assertEquals(listOf(Alert.Update(null, "e4f5a6b")), Alerts.changes(emptyList(), emptyList(), setOf("u:a1b2c3d"), next).show)
        // Updated: it goes away.
        assertEquals(setOf("u:a1b2c3d"), Alerts.changes(emptyList(), emptyList(), setOf("u:a1b2c3d"), UpdateInfo()).gone)
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), emptySet(), UpdateInfo(available = true)).show)
    }

    @Test
    fun `a ccc release is told by its version`() {
        val update = UpdateInfo(available = true, behind = 1, remoteHead = "0.7.0", version = "0.7.0", installed = "0.6.2")
        assertEquals(listOf(Alert.Update("0.7.0", "0.7.0")), Alerts.changes(emptyList(), emptyList(), emptySet(), update).show)
    }

    @Test
    fun `an update to the version already running is none (#84)`() {
        val stale = UpdateInfo(available = true, behind = 1, remoteHead = "0.7.0", version = "0.7.0", installed = "0.6.2")
        val status = Status("0.7.0", "cs", true, 0, 0, 0, update = stale)
        assertNull(status.pendingUpdate)
        assertNull(status.copy(version = "0.8.0").pendingUpdate)
        assertEquals(stale, status.copy(version = "0.6.2").pendingUpdate)
        // ccc made by hand (0.0.0-dev) says nothing: the look's own installed version decides.
        assertEquals(stale, status.copy(version = "0.0.0-dev").pendingUpdate)
        assertNull(status.copy(version = "0.0.0-dev", update = stale.copy(installed = "0.7.0")).pendingUpdate)
        assertNull(status.copy(update = stale.copy(available = false)).pendingUpdate)
        // An older ccc offering a commit: shown as it is, without a version.
        val commits = UpdateInfo(available = true, behind = 3, remoteHead = "a1b2c3d")
        assertEquals(commits, status.copy(update = commits).pendingUpdate)
        assertNull(commits.offered)
        assertEquals("0.7.0", stale.copy(version = null, remoteHead = "v0.7.0").offered)
    }

    @Test
    fun `kinds switched off in the settings are not shown`() {
        val kinds = setOf(AlertKind.APPROVAL)
        val changes = Alerts.changes(listOf(bash), listOf(error), emptySet(), kinds = kinds)
        assertEquals(listOf<Alert>(Alert.Approval(bash)), changes.show)
        // Switched off while shown: it is taken away.
        assertEquals(setOf("w:3:error"), Alerts.changes(emptyList(), listOf(error), setOf("w:3:error"), kinds = kinds).gone)
    }

    @Test
    fun `a used up usage window is told once, for the 4 hour and the weekly one, and goes away with the reset`() {
        val out = Usage(fiveHour = UsageWindow(100.0, "t1"), sevenDay = UsageWindow(100.0, "t2"))
        val first = Alerts.changes(emptyList(), emptyList(), emptySet(), usage = out)
        assertEquals(listOf(Alert.UsageLimit("5h", "t1"), Alert.UsageLimit("7d", "t2")), first.show)
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), first.show.map { it.key }.toSet(), usage = out).show)
        val reset = Usage(fiveHour = UsageWindow(3.0, "t3"), sevenDay = UsageWindow(100.0, "t2"))
        assertEquals(setOf("l:5h"), Alerts.changes(emptyList(), emptyList(), setOf("l:5h", "l:7d"), usage = reset).gone)
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), emptySet(), usage = Usage(fiveHour = UsageWindow(99.0))).show)
    }

    @Test
    fun `with Anthropic's list of limits only the ones that apply now count, a model's own too`() {
        val usage = Usage(
            // The windows an older app reads: here they disagree with the list, which is what counts.
            fiveHour = UsageWindow(100.0, "t0"),
            limits = listOf(
                LimitUsage("session", 100.0, "t1", active = false),
                LimitUsage("weekly_all", 100.0, "t2"),
                LimitUsage("weekly_scoped", 100.0, "t3", model = "Opus"),
                LimitUsage("weekly_scoped", 40.0, "t4", model = "Sonnet"),
                LimitUsage("monthly", 100.0, null),
            ),
        )
        val changes = Alerts.changes(emptyList(), emptyList(), emptySet(), usage = usage)
        assertEquals(
            listOf(Alert.UsageLimit("7d", "t2"), Alert.UsageLimit("7d", "t3", "Opus"), Alert.UsageLimit("monthly", null)),
            changes.show,
        )
        assertEquals(listOf("l:7d", "l:7d:Opus", "l:monthly"), changes.show.map { it.key })
        // The model's limit reset, the weekly one not: only its alert goes.
        val reset = usage.copy(limits = usage.limits.filterNot { it.model == "Opus" })
        assertEquals(setOf("l:7d:Opus"), Alerts.changes(emptyList(), emptyList(), changes.show.map { it.key }.toSet(), usage = reset).gone)
    }

    @Test
    fun `usage credits carry the account past its limits, so none is used up`() {
        val usage = Usage(fiveHour = UsageWindow(100.0), limits = listOf(LimitUsage("session", 100.0, "t1")), credits = true)
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), emptySet(), usage = usage).show)
        assertEquals(setOf("l:5h"), Alerts.changes(emptyList(), emptyList(), setOf("l:5h"), usage = usage).gone)
        assertEquals(emptyList<Alert>(),
            Alerts.changes(emptyList(), emptyList(), emptySet(), usage = Usage(sevenDay = UsageWindow(100.0), credits = true)).show)
    }

    @Test
    fun `an older ccc without the list is read by its windows, a model's one too`() {
        val usage = Usage(sevenDay = UsageWindow(20.0, "t1"), perModel = listOf(ModelUsage("Opus", 100.0, "t2")))
        assertEquals(listOf(Alert.UsageLimit("7d", "t2", "Opus")), Alerts.changes(emptyList(), emptyList(), emptySet(), usage = usage).show)
        assertEquals(LimitUsage("weekly_all", 20.0, "t1"), usage.applying(LimitUsage.WEEKLY))
        assertNull(usage.applying(LimitUsage.SESSION))
    }

    @Test
    fun `a switched off limit kind silences the usage alert too`() {
        val out = Usage(fiveHour = UsageWindow(100.0))
        assertEquals(emptyList<Alert>(), Alerts.changes(emptyList(), emptyList(), emptySet(), kinds = setOf("done"), usage = out).show)
    }
}
