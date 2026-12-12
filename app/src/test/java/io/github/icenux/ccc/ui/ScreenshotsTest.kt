package io.github.icenux.ccc.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import io.github.icenux.ccc.data.Language
import io.github.icenux.ccc.data.Pipeline
import io.github.icenux.ccc.data.PipelineInput
import io.github.icenux.ccc.data.PipelineNode
import io.github.icenux.ccc.data.PipelineRun
import io.github.icenux.ccc.data.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.data.Analytics
import io.github.icenux.ccc.data.CccSettings
import io.github.icenux.ccc.data.Choice
import io.github.icenux.ccc.data.AppRelease
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.GitState
import io.github.icenux.ccc.data.ListDetail
import io.github.icenux.ccc.data.ConversationTokens
import io.github.icenux.ccc.data.DayTokens
import io.github.icenux.ccc.data.GoalBrief
import io.github.icenux.ccc.data.Goals
import io.github.icenux.ccc.data.LiveSession
import io.github.icenux.ccc.data.ModelTokens
import io.github.icenux.ccc.data.Review
import io.github.icenux.ccc.data.Reviews
import io.github.icenux.ccc.data.Routine
import io.github.icenux.ccc.data.RoutineKind
import io.github.icenux.ccc.data.Routines
import io.github.icenux.ccc.data.TelegramState
import io.github.icenux.ccc.data.WorkflowEvent
import io.github.icenux.ccc.data.WorkflowRun
import io.github.icenux.ccc.data.WorkflowStep
import io.github.icenux.ccc.data.WorkflowTemplate
import io.github.icenux.ccc.data.Workflows
import io.github.icenux.ccc.data.Task
import io.github.icenux.ccc.data.Tasks
import io.github.icenux.ccc.data.ConversationDetail
import io.github.icenux.ccc.data.Group
import io.github.icenux.ccc.data.LaunchChoice
import io.github.icenux.ccc.data.LaunchPresets
import io.github.icenux.ccc.data.LaunchGroup
import io.github.icenux.ccc.data.LaunchOption
import io.github.icenux.ccc.data.LaunchOptions
import io.github.icenux.ccc.data.Message
import io.github.icenux.ccc.data.Permission
import io.github.icenux.ccc.data.PromptPreset
import io.github.icenux.ccc.data.SearchHit
import io.github.icenux.ccc.data.Queued
import io.github.icenux.ccc.data.Status
import io.github.icenux.ccc.data.UpdateInfo
import io.github.icenux.ccc.data.Usage
import io.github.icenux.ccc.data.UsageWindow
import io.github.icenux.ccc.data.Waiting
import io.github.icenux.ccc.ui.theme.CccTheme
import java.io.File
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen with made-up data, rendered for real (Robolectric's native
 * graphics) — that they draw at all, and pictures of them in
 * build/screenshots/<locale>/ for docs and pull requests.
 * Czech: ./gradlew testDebugUnitTest -Pscreenshots.locale=cs is not needed —
 * the cs test class below renders the same screens in Czech.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-w411dp-h891dp-xxhdpi")
open class ScreenshotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    protected open val locale = "en"

    @Test
    fun conversations() = shot("conversations", "shop-api") {
        shell(HomeTab.CONVERSATIONS) {
            ConversationsScreen(home.copy(tab = HomeTab.CONVERSATIONS), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    @Test
    fun dashboard() = shot("dashboard", "shop-api") {
        shell(HomeTab.DASHBOARD) {
            ConversationsScreen(home.copy(tab = HomeTab.DASHBOARD), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    @Test
    fun updateBanner() = shot("update", "shop-api") {
        val update = UpdateInfo(
            available = true, behind = 1, remoteHead = "0.9.0", version = "0.9.0", installed = "0.8.1", canApply = true,
            commits = listOf("- Rate limiting for the orders API", "- Fixed the login redirect", "- Dashboard: git state"),
        )
        val status = home.status!!.copy(update = update)
        shell(HomeTab.CONVERSATIONS) {
            ConversationsScreen(home.copy(tab = HomeTab.CONVERSATIONS, status = status, waiting = emptyList(), usage = null), ListDetail.DEFAULT,
                AppRelease("1.2.0", "", ""), SnackbarHostState(), listActions)
        }
    }

    private val offered = UpdateInfo(available = true, behind = 1, remoteHead = "0.9.0", version = "0.9.0", installed = "0.8.1", canApply = true)

    @Test
    fun updateInstalling() = shot(
        "update_installing", "0.9.0",
        // While it installs there is nothing to press.
        act = { compose.onAllNodesWithText(compose.activity.getString(io.github.icenux.ccc.R.string.update_button)).assertCountEquals(0) },
    ) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(io.github.icenux.ccc.ui.theme.CccColors.Background).padding(16.dp)) {
            UpdateBanner(offered.copy(installing = "0.9.0"), pending = true) {}
        }
    }

    @Test
    fun updateInstallFailed() = shot("update_install_failed", "exit code 1") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(io.github.icenux.ccc.ui.theme.CccColors.Background).padding(16.dp)) {
            UpdateBanner(
                offered.copy(installError = "Installing ccc 0.9.0 failed (exit code 1) — see update.log; ccc was not updated."), pending = true,
            ) {}
        }
    }

    @Test
    fun restartNeeded() = shot("restart_needed", "shop-api") {
        val status = home.status!!.copy(restartNeeded = true)
        shell(HomeTab.DASHBOARD) {
            ConversationsScreen(home.copy(tab = HomeTab.DASHBOARD, status = status), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    @Test
    fun archive() = shot("archive", "old-prototype") {
        shell(HomeTab.ARCHIVE) {
            ConversationsScreen(home.copy(tab = HomeTab.ARCHIVE, filter = "proto"), ListDetail.DEFAULT, null, SnackbarHostState(),
                ConversationsActions({}, { _, _, _ -> }, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, archiveNotes = {}))
        }
    }

    @Test
    fun conversation() = shot("conversation", "Rate limiting added") {
        ConversationScreen(conversation, home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions)
    }

    /** Where Claude Code compacted the context: a mark, not a message of the person's (#126). */
    @Test
    fun conversationCompacted() {
        val compacted = conversation.copy(
            detail = conversation.detail!!.copy(permissions = emptyList(), queued = emptyList(), status = "idle"),
            messages = listOf(
                Message(0, "human", "Add rate limiting to GET /orders.", "2026-10-21T18:02:00+00:00"),
                Message(1, "assistant_text", "Done: 60 requests a minute per API key.", "2026-10-21T18:20:00+00:00"),
                Message(2, "compact", "", "2026-10-21T19:05:00+00:00"),
                Message(3, "human", "Now the admin endpoints too.", "2026-10-21T19:06:00+00:00"),
            ),
        )
        shot("conversation_compacted", "Now the admin endpoints too.") {
            ConversationScreen(compacted, home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions)
        }
    }

    /** A message with a screenshot, sent from the app, and one Claude took and read (#113). */
    @Test
    fun conversationImages() {
        fun picture(color: Int) = android.graphics.Bitmap.createBitmap(640, 400, android.graphics.Bitmap.Config.ARGB_8888).let { bitmap ->
            android.graphics.Canvas(bitmap).apply {
                drawColor(color)
                val paint = android.graphics.Paint().apply { this.color = android.graphics.Color.WHITE; textSize = 64f }
                drawText("500 Internal Server Error", 30f, 220f, paint)
            }
            java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        val sent = picture(android.graphics.Color.rgb(120, 30, 40))
        val read = picture(android.graphics.Color.rgb(20, 60, 90))
        val withImages = conversation.copy(
            detail = conversation.detail!!.copy(permissions = emptyList(), queued = emptyList(), status = "idle"),
            messages = listOf(
                Message(0, "human", "The checkout page fails, see the screenshot.\n\n[Image: /home/user/.local/share/ccc/images/1/0a1b.png]",
                    "2026-10-21T18:02:00+00:00"),
                Message(1, "tool_call", "Bash: npx playwright screenshot http://localhost:3000/checkout", "2026-10-21T18:03:00+00:00"),
                Message(2, "tool_result", "", "2026-10-21T18:03:10+00:00", images = 1),
                Message(3, "assistant_text", "The 500 comes from the missing `TAX_RATE` setting; I added a default and the page loads again.",
                    "2026-10-21T18:04:00+00:00"),
            ),
        )
        shot("conversation_images", "TAX_RATE", act = {
            val label = compose.activity.getString(io.github.icenux.ccc.R.string.image)
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().size == 2 }
        }) {
            ProvideImages(ImageSource(1) { path -> if (path.contains("messages")) read else sent }) {
                ConversationScreen(withImages, home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions)
            }
        }
    }

    /** The usage window over a conversation: its account's limits and its context (#82). */
    @Test
    fun usagePeek() {
        val peek = UsagePeek(loading = false, usage = Usage(UsageWindow(64.0), UsageWindow(38.0), account = "work", plan = "max"), statusline = true)
        val detail = conversation.detail!!.copy(account = "work", accountColor = "#5fd75f", tokensToday = 1_240_000)
        shot("usage_peek", "Rate limiting added", act = {
            compose.onNodeWithContentDescription(compose.activity.getString(io.github.icenux.ccc.R.string.usage_peek)).performClick()
        }) {
            ConversationScreen(conversation.copy(detail = detail, peek = peek), home.promptPresets, home.ownGroups, false,
                SnackbarHostState(), conversationActions)
        }
    }

    /** No context reported: the window offers to connect ccc's status line for the account. */
    @Test
    fun usagePeekNoContext() {
        val peek = UsagePeek(loading = false, usage = Usage(UsageWindow(64.0), UsageWindow(38.0), account = "work", plan = "max"), statusline = false)
        val detail = conversation.detail!!.copy(account = "work", accountColor = "#5fd75f", context = null)
        shot("usage_peek_no_context", "Rate limiting added", act = {
            compose.onNodeWithContentDescription(compose.activity.getString(io.github.icenux.ccc.R.string.usage_peek)).performClick()
        }) {
            ConversationScreen(conversation.copy(detail = detail, peek = peek), home.promptPresets, home.ownGroups, false,
                SnackbarHostState(), conversationActions)
        }
    }

    @Test
    fun askQuestion() {
        val screen = "──────────────\n ☐ Approach\n\nWhich approach should we use for the rate limit?\n\n" +
            "❯ 1. Token bucket\n     Smooth, allows short bursts\n  2. Fixed window\n     Simple, but spikes at the edges\n  3. Type something.\n" +
            "──────────────\n  4. Chat about this\n\nEnter to select · ↑/↓ to navigate · Esc to cancel\n"
        val prompt = io.github.icenux.ccc.data.TerminalPrompts.detect(screen)!!
        shot("ask_question", "Which approach") {
            ConversationScreen(conversation.copy(prompt = prompt), home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions)
        }
    }

    @Test
    fun mention() = shot("mention", "src/api/limits.py") {
        ConversationScreen(
            conversation.copy(mentions = listOf("src/api/limits.py", "src/api/orders.py", "tests/api/test_limits.py")),
            home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions,
        )
    }

    /** Slash commands in the chat (#132): each one as typed, what it printed under it — not the person's messages. */
    @Test
    fun slashCommands() = shot("slash_commands", "/model opus") {
        ConversationScreen(
            conversation.copy(messages = conversation.messages + listOf(
                Message(5, "command", "/model opus", "2026-10-21T18:14:00+00:00"),
                Message(6, "command_output", "Set model to Opus 5.5", "2026-10-21T18:14:00+00:00"),
                Message(7, "command", "/context", "2026-10-21T18:15:00+00:00"),
                Message(8, "command_output", "Context Usage\nModel: claude-opus-5-5\nTokens: 12.6k / 1m (1%)\n\nSystem prompt  3.1k\n" +
                    "System tools  8.2k\nMemory files  0.9k\nMessages  0.4k\nFree space  987.4k", "2026-10-21T18:15:00+00:00"),
                Message(9, "human", "Now the admin endpoints too.", "2026-10-21T18:16:00+00:00"),
            )),
            home.promptPresets, home.ownGroups, false, SnackbarHostState(), conversationActions,
        )
    }

    /** "/co": the conversation's commands as Claude Code names them, with what goes after each (#132). */
    @Test
    fun slashMenu() = shot("slash_menu", "Rate limiting added", act = {
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("/co")
    }) {
        ConversationScreen(conversation.copy(commands = slashList), home.promptPresets, home.ownGroups, false, SnackbarHostState(),
            conversationActions)
    }

    /** "/btw " being written: how the command is used, under the message box (#132). */
    @Test
    fun slashHint() = shot("slash_hint", "Rate limiting added", act = {
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("/btw ")
    }) {
        ConversationScreen(conversation.copy(commands = slashList), home.promptPresets, home.ownGroups, false, SnackbarHostState(),
            conversationActions)
    }

    @Test
    fun tasks() = shot("tasks", "admin endpoints") {
        shell(HomeTab.CONVERSATIONS, Screen.ConversationDetail(1, PAGE_QUEUE)) {
            ConversationDetailScreen(home.conversations.first(), emptyList(), overviewSample, null, tasksState.tasks, null, SnackbarHostState(),
                detailActions, firstPage = PAGE_QUEUE)
        }
    }

    /** Its account and the choice to move it to another one (ccc #416). */
    @Test
    fun conversationAccount() = shot("conversation_account", "shop-api") {
        shell(HomeTab.CONVERSATIONS, Screen.ConversationDetail(1)) {
            ConversationDetailScreen(home.conversations.first().copy(account = ""), emptyList(), overviewSample, null, tasksState.tasks,
                null, SnackbarHostState(), detailActions, accounts = accountsSample)
        }
    }

    @Test
    fun conversationAccountMove() = shot("conversation_account_move", "shop-api", dialog = true, act = {
        compose.onAllNodesWithText(compose.activity.getString(io.github.icenux.ccc.R.string.account_move)).onFirst().performClick()
    }) {
        ConversationDetailScreen(home.conversations.first().copy(account = ""), emptyList(), overviewSample, null, tasksState.tasks,
            null, SnackbarHostState(), detailActions, accounts = accountsSample)
    }

    @Test
    fun conversationAccountMoving() = shot("conversation_account_moving", "shop-api") {
        ConversationDetailScreen(home.conversations.first().copy(account = "", switchTo = "work"), emptyList(), overviewSample, null,
            tasksState.tasks, null, SnackbarHostState(), detailActions, accounts = accountsSample)
    }

    @Test
    fun reviews() = shot("reviews", "hits()") {
        AgentsScreen(agentsState, "shop-api", 0, SnackbarHostState(), agentsActions)
    }

    @Test
    fun workflow() = shot("workflow", "Add caching") {
        AgentsScreen(agentsState, "shop-api", 2, SnackbarHostState(), agentsActions)
    }

    @Test
    fun routines() = shot("routines", "Nightly") {
        RoutinesScreen(routinesState, home.conversations, SnackbarHostState(), RoutinesActions({}, { _, _ -> }, {}, { _, _ -> }, {}))
    }

    @Test
    fun pipelines() = shot("pipelines", "Morning digest") {
        PipelinesScreen(pipelinesState, SnackbarHostState(), PipelinesActions({}))
    }

    @Test
    fun pipeline() = shot("pipeline", "Morning digest") {
        PipelineScreen(pipelinesState, "digest", SnackbarHostState(), PipelinesActions({}))
    }

    /** A dialog with a text field never gets "idle" in Robolectric (the cursor keeps blinking): the clock is stepped by hand. */
    @Test
    fun pipeline_run_inputs() {
        compose.setContent { CccTheme { PipelineScreen(pipelinesState, "digest", SnackbarHostState(), PipelinesActions({})) } }
        compose.onAllNodesWithText("Morning digest", substring = true, useUnmergedTree = true).onFirst().assertExists()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithText(compose.activity.getString(io.github.icenux.ccc.R.string.pipeline_run)).onFirst().performClick()
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        saveWithDialog("pipeline_run_inputs")
    }

    @Test
    fun pipeline_run() = shot("pipeline_run", "#12") {
        PipelineRunScreen(pipelinesState, 12, SnackbarHostState(), PipelinesActions({}))
    }

    @Test
    fun pipeline_run_off() = shot("pipeline_run_off", "skip-permissions") {
        PipelineScreen(pipelinesState.copy(list = pipelinesState.list!!.map { it.copy(canRun = false) }), "digest", SnackbarHostState(), PipelinesActions({}))
    }

    /** An agent's model: Anthropic's models with their versions, by name (#131). */
    @Test
    fun subagent_models() {
        val labels = linkedMapOf("claude-opus-5-5" to "Opus 5.5", "claude-opus-4-8" to "Opus 4.8", "claude-sonnet-5-5" to "Sonnet 5.5",
            "claude-haiku-5-5" to "Haiku 5.5", "claude-haiku-4-5-20251001" to "Haiku 4.5", "claude-fable-5-2" to "Fable 5.2")
        val options = subagentsState.options!!.copy(models = listOf("", "inherit") + labels.keys, modelLabels = labels)
        shot("subagent_models", "Sonnet 5.5") {
            Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-4-5-20251001").forEach { model ->
                    Picker("Model", model, modelChoices(options, model, "Same as the conversation")) {}
                }
            }
        }
    }

    @Test
    fun subagents() = shot("subagents", "test-runner") {
        SubagentsScreen(subagentsState, listOf("/home/me/shop-api" to "shop-api · /home/me/shop-api"), SnackbarHostState(),
            SubagentsActions({}, {}, {}, {}, {}, { _, _ -> }, {}, { _, _, _, _ -> }))
    }

    /** The notes' half of the archive (#129). */
    @Test
    fun notes_archive() = shot("notes_archive", "ideas/api-for-android") {
        NotesScreen(notesState.copy(archived = true), SnackbarHostState(), notesActions)
    }

    @Test
    fun notes() = shot("notes", "ideas/api-for-android") {
        NotesScreen(notesState, SnackbarHostState(), notesActions)
    }

    /** A text field never gets "idle" in Robolectric (the cursor keeps blinking): the clock is stepped by hand. */
    @Test
    fun note_editor() {
        compose.setContent { CccTheme { NotesScreen(notesState.copy(open = notesState.notes!![0].copy(content = noteText)), SnackbarHostState(), notesActions) } }
        compose.mainClock.autoAdvance = false
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        save("note_editor")
    }

    @Test
    fun subagent_runs() = shot("subagent_runs", "Find usages") {
        shell(HomeTab.CONVERSATIONS, Screen.ConversationDetail(1, PAGE_SUBAGENTS)) {
            ConversationDetailScreen(home.conversations.first(), emptyList(), overviewSample, runsSample, tasksState.tasks,
                RunsState(1, runs = runsSample), SnackbarHostState(), detailActions, firstPage = PAGE_SUBAGENTS)
        }
    }

    @Test
    fun subagent_run() = shot("subagent_run", "Run the API tests") {
        SubagentRunScreen("shop-api", RunsState(1, runs = runsSample, runId = "a2", run = runsSample.runs[1]), {}, {})
    }

    /** A dialog with a text field never gets "idle" in Robolectric (the cursor keeps blinking): the clock is stepped by hand. */
    @Test
    fun subagent_create() {
        compose.setContent {
            CccTheme {
                SubagentsScreen(subagentsState, listOf("/home/me/shop-api" to "shop-api · /home/me/shop-api"), SnackbarHostState(),
                    SubagentsActions({}, {}, {}, {}, {}, { _, _ -> }, {}, { _, _, _, _ -> }))
            }
        }
        compose.onAllNodesWithText("test-runner", substring = true, useUnmergedTree = true).onFirst().assertExists()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithContentDescription(compose.activity.getString(io.github.icenux.ccc.R.string.subagent_add)).onFirst().performClick()
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        saveWithDialog("subagent_create")
    }

    @Test
    fun analytics() = shot("analytics", "mobile-app") {
        AnalyticsScreen(analyticsState, home.usage, SnackbarHostState(), {}, { _, _ -> }, {})
    }

    @Test
    fun analyticsAccounts() = shot("analytics_accounts", "Work") {
        val accounts = listOf(
            io.github.icenux.ccc.data.AccountUsage(io.github.icenux.ccc.data.Account(""), io.github.icenux.ccc.data.Usage(plan = "pro", limits = listOf(
                io.github.icenux.ccc.data.LimitUsage("session", 0.0, active = false),
                io.github.icenux.ccc.data.LimitUsage("weekly_all", 82.8, "2026-11-03T09:00:00+00:00", severity = "warning"))), isDefault = true),
            io.github.icenux.ccc.data.AccountUsage(io.github.icenux.ccc.data.Account("work", "Work"), io.github.icenux.ccc.data.Usage(plan = "max", planName = "Ultra", limits = listOf(
                io.github.icenux.ccc.data.LimitUsage("weekly_all", 12.2, "2026-11-04T18:00:00+00:00"),
                io.github.icenux.ccc.data.LimitUsage("weekly_scoped", 1.1, "2026-11-04T18:00:00+00:00", active = false, model = "Fable")))),
        )
        AnalyticsScreen(analyticsState, home.usage, SnackbarHostState(), {}, { _, _ -> }, {}, accounts)
    }

    @Test
    fun cccSettings() = shot("ccc_settings", "80 %") {
        CccSettingsScreen(settingsState, home.promptPresets, SnackbarHostState(), SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}), initialTab = 1)
    }

    @Test
    fun cccSettingsNotifications() = shot("ccc_settings_notifications", "Telegram", act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst().performScrollToIndex(2)
    }) {
        CccSettingsScreen(settingsState, home.promptPresets, SnackbarHostState(), SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}), initialTab = 2)
    }

    @Test
    fun cccSettingsRestricted() = shot("ccc_settings_restricted", "") {
        CccSettingsScreen(null, emptyList(), SnackbarHostState(), SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}),
            notifications = true, swipeTabs = true, admin = false)
    }

    @Test
    fun cccSettingsPhoneNotifications() = shot("ccc_settings_phone_notifications", "Telegram") {
        CccSettingsScreen(settingsState, home.promptPresets, SnackbarHostState(), SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}),
            initialTab = 2, notifications = true)
    }

    /** The phone speaks [locale]; the app is set to the other language — the point of the app's own choice. */
    @Test
    fun cccSettingsGeneral() {
        val appLanguage = if (locale == "en") "cs" else "en"
        Settings(compose.activity).language = appLanguage
        val wrapped = Language.wrap(compose.activity)
        val groups = if (appLanguage == "cs") listOf(Choice("project", "Podle projektu a vlastní skupiny"), Choice("own", "Jen vlastní skupiny"))
        else listOf(Choice("project", "By project, and your own groups"), Choice("own", "Only your own groups"))
        val label = Language.CHOICES.first { it.first == appLanguage }.second
        shot("ccc_settings_general", label) {
            CompositionLocalProvider(LocalContext provides wrapped, LocalConfiguration provides wrapped.resources.configuration) {
                CccSettingsScreen(settingsState.copy(groupsChoices = groups), home.promptPresets, SnackbarHostState(),
                    SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}), initialTab = 0, language = appLanguage)
            }
        }
    }

    @Test
    fun liveSessions() = shot("live_sessions", "refactor-auth") {
        shell(HomeTab.SESSIONS) {
            ConversationsScreen(home.copy(tab = HomeTab.SESSIONS), ListDetail.DEFAULT, null, SnackbarHostState(), listActions,
                listOf(LiveSession("a1", "refactor-auth", "/home/you/projects/shop-api", "interactive", "busy"),
                    LiveSession("b2", "nightly-etl", "/home/you/projects/data-pipeline", "background", "idle")))
        }
    }

    @Test
    fun search() = shot("search", "shop-api", dialog = true, act = { tap(io.github.icenux.ccc.R.string.search) }) {
        shell(HomeTab.DASHBOARD) {
            ConversationsScreen(home.copy(tab = HomeTab.DASHBOARD), ListDetail.DEFAULT, null, SnackbarHostState(), listActions, search = searchState)
        }
    }

    @Test
    fun approvals() = shot("approvals", "shop-api", dialog = true, act = { tap(io.github.icenux.ccc.R.string.bell) }) {
        shell(HomeTab.DASHBOARD) {
            // The bell lists all that waits (#130): an approval, a question in a terminal, an error, a finished reply, an update.
            val question = io.github.icenux.ccc.data.Alert.Question(2, "docs-site",
                io.github.icenux.ccc.data.TerminalPrompt("Do you want to publish the changelog?",
                    listOf(io.github.icenux.ccc.data.PromptOption(1, "Yes", true), io.github.icenux.ccc.data.PromptOption(2, "No", false))))
            ConversationsScreen(
                home.copy(tab = HomeTab.DASHBOARD, permissions = listOf(permission), questions = listOf(question),
                    waiting = home.waiting + Waiting(5, "infra", "done", "done"),
                    status = home.status!!.copy(update = io.github.icenux.ccc.data.UpdateInfo(available = true, remoteHead = "abc1234", version = "0.2.0"))),
                ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    @Test
    fun approvalsScreen() = shot("approvals_screen", "Bash") {
        ApprovalsScreen(listOf(permission), SnackbarHostState(), {}, {}, { _, _, _ -> })
    }

    private fun tap(label: Int) {
        compose.onAllNodesWithContentDescription(compose.activity.getString(label)).onFirst().performClick()
        compose.waitForIdle()
    }

    @Test
    fun newConversation() = shot("new_conversation", "shop-api") {
        Box {
            ConversationsScreen(home.copy(tab = HomeTab.TASKS), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
            NewConversationSheet(
                NewConversationState(launchOptions, listOf("/home/you/projects/shop-api", "/home/you/projects/docs-site"),
                    presets = LaunchPresets(presets = listOf(LaunchChoice(listOf("perm_plan", "model_opus"), name = "Review"),
                        LaunchChoice(listOf("perm_skip", "model_sonnet"), name = "Quick fix"))),
                    accounts = io.github.icenux.ccc.data.Accounts(listOf(
                        io.github.icenux.ccc.data.Account("", color = "#5f87ff"),
                        io.github.icenux.ccc.data.Account("work", "work", color = "#5fd75f")), default = "work"),
                    allowed = io.github.icenux.ccc.data.AllowedFolders(listOf("/home/you/projects"), roots = true)),
                SnackbarHostState(), {}, {}, {}, {}, {},
            )
        }
    }

    @Test
    fun newConversationFolderDenied() = shot("new_conversation_folder_denied", "shop-api") {
        Box {
            ConversationsScreen(home.copy(tab = HomeTab.TASKS), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
            NewConversationSheet(
                NewConversationState(launchOptions, listOf("/home/you/projects/shop-api"),
                    folderDenied = "The API may not use this folder. Allow it on the computer: ccc api roots --add /home/you/projects/new-app"),
                SnackbarHostState(), {}, {}, {}, {}, {},
            )
        }
    }

    @Test
    fun taskQueue() = shot("task_queue", "admin endpoints") {
        shell(HomeTab.TASKS) {
            ConversationsScreen(home.copy(tab = HomeTab.TASKS), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    private val overviewSample = io.github.icenux.ccc.data.Overview(
        now = io.github.icenux.ccc.data.OverviewNow(
            state = "working", stateLabel = "Working", pending = 1,
            lastEvent = io.github.icenux.ccc.data.OverviewEvent("tool_call", "Edit api/limits.py", "2026-11-09T10:30:00"),
        ),
        changes = io.github.icenux.ccc.data.OverviewChanges(
            branch = "feature/rate-limit", added = 42, removed = 7, ahead = 2,
            files = listOf(
                io.github.icenux.ccc.data.OverviewFile("api/limits.py", "modified", 38, 5),
                io.github.icenux.ccc.data.OverviewFile("tests/api/test_limits.py", "new"),
            ),
        ),
        usage = io.github.icenux.ccc.data.OverviewUsage(
            total = 1_240_000, today = 86_000,
            days = listOf(0L, 12_000L, 0L, 40_000L, 22_000L, 9_000L, 86_000L).mapIndexed { i, t ->
                io.github.icenux.ccc.data.OverviewDay("2026-11-0${i + 3}", t)
            },
            models = listOf(io.github.icenux.ccc.data.OverviewModel("claude-opus-4", 1_100_000)),
        ),
        errors = io.github.icenux.ccc.data.OverviewErrors(
            count = 1,
            recent = listOf(io.github.icenux.ccc.data.OverviewFailure(1, "2026-11-08T09:00:00", "rate_limited", "Usage limit reached")),
        ),
    )

    @Test
    fun conversationDetail() = shot("conversation_detail", "pytest -q tests/api") {
        shell(HomeTab.CONVERSATIONS, Screen.ConversationDetail(1)) {
            ConversationDetailScreen(home.conversations.first(), listOf(permission), overviewSample, null, tasksState.tasks, null,
                SnackbarHostState(), detailActions)
        }
    }

    @Test
    fun goalLoop() = shot("goal_loop", "Rate limit per API key") {
        shell(HomeTab.CONVERSATIONS, Screen.Agents(1, 1)) {
            AgentsScreen(agentsState.copy(goals = goalsState), "shop-api", 1, SnackbarHostState(), agentsActions)
        }
    }

    @Test
    fun menu() = shot("menu", "Dashboard", act = {
        val more = compose.activity.getString(io.github.icenux.ccc.R.string.more)
        compose.onAllNodesWithText(more).onFirst().performClick()
    }) {
        shell(HomeTab.DASHBOARD) {
            ConversationsScreen(home.copy(tab = HomeTab.DASHBOARD), ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    @Test
    fun menu_restricted() = shot("menu_restricted", "Dashboard", act = {
        val more = compose.activity.getString(io.github.icenux.ccc.R.string.more)
        compose.onAllNodesWithText(more).onFirst().performClick()
    }) {
        val restricted = home.copy(tab = HomeTab.DASHBOARD, me = io.github.icenux.ccc.data.Me(admin = false, canCreate = false))
        AppShell(ShellState(Screen.Conversations, restricted, "computer.tailnet.ts.net", 1), ShellActions({}, {})) {
            ConversationsScreen(restricted, ListDetail.DEFAULT, null, SnackbarHostState(), listActions)
        }
    }

    private val servers = listOf(
        io.github.icenux.ccc.data.SavedServer("computer.tailnet.ts.net", "t1"),
        io.github.icenux.ccc.data.SavedServer("https://workstation.tailnet.ts.net:8443", "t2"),
    )

    @Test
    fun connectionServers() = shot("connection_servers", "workstation") {
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxSize().background(io.github.icenux.ccc.ui.theme.CccColors.Background).padding(16.dp),
        ) {
            SetupContent(Modifier, SetupState("computer.tailnet.ts.net", true, ListDetail.DEFAULT, servers = servers),
                SetupActions(addServer = {}), showLanguage = false)
        }
    }

    @Test
    fun setup() = shot("setup", "ccc") {
        SetupScreen(SetupState("", false, ListDetail.DEFAULT), SetupActions(), SnackbarHostState(), null)
    }

    @Test
    fun connection() = shot("connection", "computer.tailnet") {
        val devices = listOf(
            io.github.icenux.ccc.data.Device(1, "Pixel 8", lastSeenAt = "2026-10-30T12:01:00", lastIp = "100.64.0.7", current = true),
            io.github.icenux.ccc.data.Device(2, "Redmi Note 13", lastSeenAt = "2026-10-29T07:54:00", lastIp = "100.64.0.9"),
        )
        SetupScreen(SetupState("computer.tailnet.ts.net", true, ListDetail.DEFAULT, devices = devices), SetupActions(), SnackbarHostState(), {})
    }

    @Test
    fun conversationListDetails() = shot("list_details", "computer.tailnet", scrollTo = io.github.icenux.ccc.R.string.detail_path) {
        SetupScreen(SetupState("computer.tailnet.ts.net", true, setOf(ListDetail.GIT)), SetupActions(), SnackbarHostState(), {})
    }

    @Test
    fun routine_delete() = shot("routine_delete", "Nightly", dialog = true) {
        RoutinesScreen(routinesState, home.conversations, SnackbarHostState(), RoutinesActions({}, { _, _ -> }, {}, { _, _ -> }, {}))
    }

    @Test
    fun update_failed() = shot("update_failed", "Nothing to update", dialog = true) {
        UpdateOutcomeDialog(AppViewModel.UpdateOutcome(false, "Nothing to update: ccc is already at the latest commit."), {})
    }

    @Test
    fun terminal() = shot("terminal", "Welcome") {
        TerminalScreen(terminalState, "web", SnackbarHostState(), TerminalActions({}, { _, _, _ -> }, {}, {}))
    }

    private fun shot(name: String, expect: String, scrollTo: Int? = null, dialog: Boolean = false, act: (() -> Unit)? = null, content: @Composable () -> Unit) {
        compose.setContent { CccTheme { content() } }
        compose.onAllNodesWithText(expect, substring = true, useUnmergedTree = true).onFirst().assertExists()
        scrollTo?.let { compose.onAllNodesWithText(compose.activity.getString(it)).onFirst().performScrollTo() }
        act?.invoke()
        compose.waitForIdle()
        if (dialog) {
            if (name == "routine_delete") {
                val delete = compose.activity.getString(io.github.icenux.ccc.R.string.delete)
                compose.onAllNodesWithContentDescription(delete).onFirst().performClick()
                compose.waitForIdle()
            }
            saveWithDialog(name)
        } else save(name)
    }

    /** The screen inside the side menu and bottom bar, as the app shows it. */
    @Composable
    private fun shell(tab: HomeTab, screen: Screen = Screen.Conversations, content: @Composable () -> Unit) {
        AppShell(
            ShellState(screen, home.copy(tab = tab), "computer.tailnet.ts.net", 1),
            ShellActions({}, {}),
            content,
        )
    }

    /** The dialog is a window of its own: lay its picture over the dimmed screen below. */
    private fun saveWithDialog(name: String) {
        val screen = compose.activity.window.decorView.drawToBitmap()
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val box = window.drawToBitmap()
        val out = screen.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.argb(120, 0, 0, 0))
        canvas.drawBitmap(box, (out.width - box.width) / 2f, (out.height - box.height) / 2f, null)
        val folder = File("build/screenshots/$locale").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun save(name: String) {
        val bitmap = compose.activity.window.decorView.drawToBitmap()
        val folder = File("build/screenshots/$locale").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val digestRun = PipelineRun(12, "digest", "Morning digest", "running", "running", trigger = "manually",
            startedAt = "2026-12-10T07:30:00", waitingNode = "ask", input = mapOf("repo" to "nekdo/proj"),
            nodes = listOf(
                PipelineNode("issues", "http", "HTTP", "Open issues", "done", "done",
                    output = "[{\"number\": 41, \"title\": \"Rate limit on admin endpoints\"},\n {\"number\": 44, \"title\": \"Flaky test_limits\"}]", attempt = 1),
                PipelineNode("sum", "ai", "AI", "Summary", "done", "done",
                    output = "Two open issues: the admin endpoints need a rate limit, and test_limits fails now and then.\nSuggest: fix #44 first.", attempt = 1),
                PipelineNode("ask", "approval", "approval", "Send it?", "waiting", "waits for you"),
                PipelineNode("tell", "notify", "notify", "Tell me", "pending", "waits to run"),
            ))
        val pipelinesState = PipelinesState(
            list = listOf(
                Pipeline("digest", "Morning digest", "Sums up the open issues each morning and asks before it sends them.",
                    "issues (HTTP) → sum (AI) → ask (approval) → tell (notify)", listOf("daily 07:30", "manually"),
                    nextRunAt = "2026-12-11T07:30:00", inputs = listOf(PipelineInput("repo", "nekdo/proj", "The repository to read")),
                    lastRun = digestRun.copy(nodes = emptyList(), input = emptyMap()), canRun = true),
                Pipeline("release-check", "Release check", steps = "tests (shell) → changelog (AI) → review (approval)",
                    triggers = listOf("manually"), enabled = false,
                    lastRun = PipelineRun(9, "release-check", status = "failed", statusLabel = "failed", startedAt = "2026-12-09T18:02:00")),
            ),
            name = "digest",
            runs = listOf(digestRun.copy(nodes = emptyList(), input = emptyMap()),
                PipelineRun(11, "digest", status = "succeeded", statusLabel = "succeeded", trigger = "daily 07:30", startedAt = "2026-12-09T07:30:00"),
                PipelineRun(10, "digest", status = "failed", statusLabel = "failed", trigger = "daily 07:30", error = "HTTP 503 from the issues API",
                    startedAt = "2026-12-08T07:30:00")),
            run = digestRun,
        )
        val listActions = ConversationsActions({}, { _, _, _ -> }, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {})
        val slashList = io.github.icenux.ccc.data.SlashCommandList(listOf(
            io.github.icenux.ccc.data.SlashCommand("btw", "Ask a side question without interrupting Claude's work", "<question>"),
            io.github.icenux.ccc.data.SlashCommand("code-review", "Review the current diff or a PR for bugs",
                "[low|medium|high] [<pr#>|<branch>]", listOf("review")),
            io.github.icenux.ccc.data.SlashCommand("compact", "Free up context by summarizing the conversation so far",
                "<optional custom summarization instructions>"),
            io.github.icenux.ccc.data.SlashCommand("config", "Set a setting by key", "key=value", listOf("settings")),
            io.github.icenux.ccc.data.SlashCommand("context", "Show current context usage"),
            io.github.icenux.ccc.data.SlashCommand("usage", "Show session cost, plan usage", aliases = listOf("cost", "stats")),
        ), fromClaude = true)
        val conversationActions = ConversationActions(
            {}, { _, _ -> }, {}, {}, { _, _, _ -> }, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {},
        )
        val terminalState = TerminalState(
            5,
            io.github.icenux.ccc.data.Terminal(
                "\u001b[38;5;214m✻\u001b[0m \u001b[1mWelcome to Claude Code!\u001b[0m\n\n" +
                    "  \u001b[2m/help for help, /status for your current setup\u001b[0m\n\n" +
                    "\u001b[38;5;74m> \u001b[0mAdd caching to GET /products\n\n" +
                    "\u001b[32m●\u001b[0m I'll add a Redis cache with a 60 s TTL.\n\n" +
                    "\u001b[1mDo you want to make this edit to src/api/products.py?\u001b[0m\n" +
                    " \u001b[38;5;74m❯ 1. Yes\u001b[0m\n   2. Yes, and don't ask again this session\n   3. No, and tell Claude what to do differently\n",
                100, 30, 3, 9,
            ),
        )
        val agentsActions = AgentsActions({}, { _, _, _, _ -> }, {}, {}, { _, _, _, _ -> }, {}, { _, _, _, _, _ -> }, { _, _, _ -> }, {})

        val agentsState = AgentsState(
            1,
            reviews = Reviews(active = false, reviews = listOf(
                Review(4, "done", "done", verdict = "FAIL", round = 1, maxRounds = 3, untilPass = true,
                    scope = "2 runs since the last review (4f2a9c1, 9b1d77a)",
                    report = "1. src/api/limits.py:5 — hits() counts per process, not per API key across workers.\n" +
                        "2. No test for the 429 Retry-After header.\n\nVERDICT: FAIL — the limit isn't shared between workers.",
                    canApply = true, createdAt = "2026-10-21T20:20:00"),
                Review(3, "done", "done", verdict = "PASS", scope = "run 8c0d1e2", report = "VERDICT: PASS — clean rename.",
                    createdAt = "2026-10-21T18:10:00"),
            )),
            goals = Goals(), workflows = Workflows(runs = listOf(
                WorkflowRun(2, "plan-build-review", "Add caching to GET /products", round = 1, maxRounds = 3, status = "waiting",
                    statusLabel = "waits for you", steps = listOf(WorkflowStep("plan", "done"), WorkflowStep("your approval", "waits"),
                        WorkflowStep("build", "to_come"), WorkflowStep("review ×2", "to_come")),
                    events = listOf(WorkflowEvent("plan", "plan", "planner", 1, "done",
                        output = "1. Cache in Redis for 60 s keyed by query\n2. Invalidate on product update\n3. Tests for hit / miss / invalidation")),
                    createdAt = "2026-10-21T20:30:00"),
            ), active = true, waiting = true),
            templates = listOf(WorkflowTemplate("plan-build-review", "Plan → approval → build → review",
                "plan → your approval → build → review ×2  (back to build at most 3×)")),
        )

        val routinesState = Routines(
            kinds = listOf(RoutineKind("daily", "Every day at", "e.g. 18:00"), RoutineKind("cron", "Cron pattern", "e.g. 0 22 * * *")),
            routines = listOf(
                Routine(1, 1, "shop-api", "Nightly dependencies", "Update dependencies, run the tests and open a PR", "daily", "22:00",
                    "every day at 22:00", nextRunAt = "2026-10-22T22:00:00", lastStatus = "queued in its conversation"),
                Routine(2, 3, "data-pipeline", "Weekly report", "Summarise last week's failed jobs", "weekly", "monday 08:00",
                    "Mondays at 08:00", fresh = true, enabled = false),
            ),
        )

        val runsSample = io.github.icenux.ccc.data.SubagentRuns(
            io.github.icenux.ccc.data.SubagentSummary(total = 4, running = 1, errors = 1, spanMs = 423_000, tokens = 190_600),
            listOf(
                io.github.icenux.ccc.data.SubagentRun("a1", kind = "Explore", description = "Find usages of the API client", status = "done",
                    started = "2026-10-22T10:00:00Z", ended = "2026-10-22T10:02:10Z", durationMs = 130_000, tokens = 52_000, toolCount = 14, model = "haiku"),
                io.github.icenux.ccc.data.SubagentRun("a2", kind = "test-runner", description = "Run the API tests", status = "done",
                    started = "2026-10-22T10:02:20Z", ended = "2026-10-22T10:05:00Z", durationMs = 160_000, tokens = 98_400, toolCount = 6, model = "haiku",
                    background = true, prompt = "Run pytest -q tests/api and report only the failures.",
                    result = "42 passed, 1 failed: tests/api/test_orders.py::test_refund.",
                    steps = listOf(
                        io.github.icenux.ccc.data.SubagentStep(0, "Bash", "pytest -q tests/api", offsetMs = 1_000, durationMs = 120_000, error = "Exit code 1"),
                        io.github.icenux.ccc.data.SubagentStep(1, "Read", "tests/api/test_orders.py", offsetMs = 125_000, durationMs = 2_000),
                    )),
                io.github.icenux.ccc.data.SubagentRun("a3", parentId = "a1", kind = "Explore", description = "Check the callers in the app", status = "running",
                    started = "2026-10-22T10:01:00Z", durationMs = 70_000, tokens = 36_000, toolCount = 5, model = "haiku", depth = 2),
                io.github.icenux.ccc.data.SubagentRun("a4", parentId = "a3", kind = "general-purpose", description = "Read the payment module", status = "error",
                    started = "2026-10-22T10:01:20Z", durationMs = 25_000, tokens = 4_200, toolCount = 3, model = "haiku", depth = 3),
            ),
        )

        val notesActions = NotesActions({}, {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, {})
        const val noteText = "# Shopping list\n\n- [ ] coffee\n- [ ] AA batteries\n- [x] milk\n\nRemember the **receipt** for the warranty.\n"
        val notesState = io.github.icenux.ccc.ui.NotesState(
            notes = listOf(
                io.github.icenux.ccc.data.Note("shopping.md", "Shopping list", 96, "2026-11-25T18:21:00+01:00", "96-1"),
                io.github.icenux.ccc.data.Note("ideas/api-for-android.md", "Notes in the API for Android", 410, "2026-11-25T09:05:00+01:00", "410-1"),
                io.github.icenux.ccc.data.Note("work/monday-meeting.md", "Monday meeting", 180, "2026-11-23T14:30:00+01:00", "180-1"),
            ),
        )

        val subagentsState = io.github.icenux.ccc.ui.SubagentsState(
            path = "/home/me/shop-api",
            agents = listOf(
                io.github.icenux.ccc.data.Subagent("test-runner", "Runs the tests and reports only the result. Use after every change.", "project",
                    listOf("Bash", "Read", "Grep"), "haiku", file = "test-runner.md"),
                io.github.icenux.ccc.data.Subagent("code-reviewer", "Reviews code changes for bugs and security problems. Use proactively after code is written.",
                    "project", listOf("Read", "Grep", "Glob", "Bash"), "sonnet", file = "code-reviewer.md"),
                io.github.icenux.ccc.data.Subagent("draft", "", "project", null, "", problem = "no description", file = "draft.md"),
                io.github.icenux.ccc.data.Subagent("code-explorer", "Maps where code is used before a refactor.", "user", listOf("Read", "Grep", "Glob"), "haiku",
                    file = "code-explorer.md"),
            ),
            options = io.github.icenux.ccc.data.SubagentOptions(
                templates = listOf(io.github.icenux.ccc.data.SubagentTemplate("test-runner", "Test runner", "Runs the tests and reports only the result.", listOf("Bash"), "haiku", "You run the tests.")),
                access = listOf(
                    io.github.icenux.ccc.data.SubagentChoice("read", "Only read and search (safe)", listOf("Read", "Grep", "Glob")),
                    io.github.icenux.ccc.data.SubagentChoice("run", "Also run commands (tests, git …)", listOf("Read", "Grep", "Glob", "Bash")),
                ),
                effort = listOf(io.github.icenux.ccc.data.SubagentChoice("balanced", "Balanced (Sonnet)", model = "sonnet")),
                models = listOf("", "sonnet", "opus", "haiku"),
            ),
        )

        val analyticsState = Analytics(
            2026, 10, "October 2026", 3_643_987,
            byDay = (1..21).map { DayTokens("2026-10-%02d".format(it), (it * 37_000L) % 260_000 + 20_000) },
            byModel = listOf(ModelTokens("claude-sonnet-5-5", 3_157_987), ModelTokens("claude-opus-5-5", 486_000)),
            byConversation = listOf(ConversationTokens(4, "mobile-app", tokens = 3_017_988, success = 18),
                ConversationTokens(1, "shop-api", tokens = 486_000, success = 4, rateLimited = 1)),
            blockedMinutes = 12.5, reserve = 80,
        )

        val accountsSample = io.github.icenux.ccc.data.Accounts(listOf(
            io.github.icenux.ccc.data.Account(""),
            io.github.icenux.ccc.data.Account("work", "work", color = "#5f87ff"),
            io.github.icenux.ccc.data.Account("local", "local", kind = "command"),
        ))
        val settingsState = CccSettings(
            language = "auto", languages = listOf(Choice("auto", "Auto (system)"), Choice("en", "English"), Choice("cs", "Čeština")),
            groups = "project", groupsChoices = listOf(Choice("project", "By project, and your own groups"), Choice("own", "Only your own groups")),
            continueText = "Continue where you stopped.", usageReserve = 80, reserveChoices = listOf(50, 80, 90), switchAtLimit = true,
            reviewModel = "", reviewModels = listOf(Choice("", "Same as the conversation"), Choice("opus", "Opus")),
            sendChoices = listOf(Choice("", "Only save to the folder")), telegram = TelegramState(true, "123456789", true),
            launchPresets = listOf("Quick fix", "Review"),
        )
        val tasksActions = TasksActions({ _, _, _ -> }, { _, _, _, _ -> }, {}, { _, _ -> }, {}, {})
        val detailActions = DetailActions({}, {}, {}, {}, { _, _, _ -> }, tasksActions)

        val tasksState = TasksState(1, Tasks(paused = false, autoContinue = true, tasks = listOf(
            Task(9, "Add rate limiting to the admin endpoints too"),
            Task(10, "Run the full test suite and fix anything that fails", notBefore = "2026-10-22T23:30:00"),
            Task(11, "Nightly: update dependencies and open a PR", byRoutine = true),
        )))

        val searchState = SearchState(
            query = "rate limiting",
            hits = listOf(
                SearchHit(1, "shop-api", "2026-10-21T18:13:00+00:00", "assistant_text",
                    "Rate limiting added: • GET /orders and GET /orders/{id} allow 60 requests/min per API key…"),
                SearchHit(1, "shop-api", "2026-10-21T18:02:00+00:00", "human",
                    "Add rate limiting to GET /orders — 60 requests a minute per API key."),
                SearchHit(6, "old-prototype", "2026-09-02T09:40:00+00:00", "assistant_text",
                    "…no rate limiting yet, the prototype trusts every client…"),
            ),
        )

        val permission = Permission(
            id = 1, conversationId = 1, tool = "Bash", conversation = "shop-api",
            input = buildJsonObject { put("command", JsonPrimitive("pytest -q tests/api")) },
        )

        val goalsState = Goals(active = true, goals = listOf(
            io.github.icenux.ccc.data.Goal(
                3, "Rate limit per API key", "pytest -q", round = 2, maxRounds = 5, status = "running", statusLabel = "running",
                phaseLabel = "Claude works on round 2",
                lastReason = "→ pytest -q tests/api\n✓ 8 passed in 2.1s\nreview: reading the diff…\nsrc/api/limits.py +42 -7",
                createdAt = java.time.LocalDateTime.now().minusMinutes(2).toString(),
            ),
        ))

        val home = HomeState(
            queue = listOf(
                QueueEntry(1, "shop-api", Task(11, "Add rate limiting to the admin endpoints too"), 0, false),
                QueueEntry(3, "data-pipeline", Task(12, "Fix the 3 failing pytest tests in the nightly import",
                    notBefore = "2026-10-22T22:00:00", byRoutine = true), 0, false),
                QueueEntry(2, "docs-site", Task(13, "Update the changelog for release 2.1"), 0, false),
                QueueEntry(5, "infra", Task(14, "Check dependency updates and open a pull request", byRoutine = true), 0, false),
            ),
            status = Status("0.1.0", "en", daemonRunning = true, conversations = 5, running = 2, needsApproval = 1),
            usage = Usage(UsageWindow(64.0), UsageWindow(38.0)),
            permissions = listOf(permission),
            waiting = listOf(Waiting(1, "shop-api", "approval", "waits for approval"),
                Waiting(3, "data-pipeline", "error", "error")),
            ownGroups = listOf("Release 2.1"),
            promptPresets = listOf(PromptPreset(1, "Tests", "Run the full test suite", sendNow = true),
                PromptPreset(2, "Commit", "Commit what you have", sendNow = false)),
            archived = listOf(
                Conversation(6, "old-prototype", "/home/you/projects/old-prototype", "idle", "headless", archived = true),
                Conversation(7, "spike-auth", "/home/you/projects/spike-auth", "idle", "interactive", archived = true),
            ),
            loaded = true,
            live = true,
            conversations = listOf(
                Conversation(1, "shop-api", "/home/you/projects/shop-api", "running", "interactive", pending = 2, model = "Opus 4.7", account = "work", accountColor = "#5f87ff",
                    needsApproval = true, group = Group("own:Release 2.1", "Release 2.1"),
                    git = GitState("feature/rate-limit", 12, 3, 2, 0),
                    goal = GoalBrief(7, "running", "running", "Claude works on round 3", 3, 5)),
                Conversation(2, "docs-site", "/home/you/projects/docs-site", "waiting_retry", "interactive", pending = 1,
                    group = Group("own:Release 2.1", "Release 2.1"),
                    git = GitState("main", 0, 0, 0, 1)),
                Conversation(3, "data-pipeline", "/home/you/projects/data-pipeline", "blocked_error", "headless",
                    lastError = "pytest failed: 3 tests", group = Group("project:/home/you/projects/data-pipeline", "data-pipeline")),
                Conversation(4, "mobile-app", "/home/you/projects/mobile-app", "idle", "interactive", unseen = true,
                    group = Group("project:/home/you/projects/mobile-app", "mobile-app"),
                    git = GitState("fix/login-crash", 4, 1, 1, 0)),
                Conversation(5, "infra", "/home/you/projects/infra", "running", "remote_control",
                    group = Group("project:/home/you/projects/infra", "infra"),
                    goal = GoalBrief(8, "passed", "met", "", 2, 5)),
            ),
        )

        val conversation = ConversationState(
            id = 1,
            detail = ConversationDetail(
                1, "shop-api", "/home/you/projects/shop-api", "running", "interactive", pending = 1,
                flags = "bypass permissions · Opus · effort max", model = "Opus 4.7",
                context = io.github.icenux.ccc.data.ContextFill(62.0, 124000, 200000),
                queued = listOf(Queued(9, "Add rate limiting to the admin endpoints too")),
                permissions = listOf(permission),
            ),
            messages = listOf(
                Message(0, "human", "Add rate limiting to GET /orders — 60 requests a minute per API key.",
                    "2026-10-21T18:02:00+00:00"),
                Message(1, "tool_call", "Edit: src/api/limits.py", "2026-10-21T18:03:00+00:00"),
                Message(2, "tool_result", "The file src/api/limits.py has been updated.", "2026-10-21T18:03:00+00:00"),
                Message(3, "tool_call", "Bash: pytest -q tests/api/test_orders.py", "2026-10-21T18:04:00+00:00"),
                Message(4, "assistant_text", "Rate limiting added:\n• GET /orders and GET /orders/{id} allow 60 requests/min " +
                    "per API key\n• limits live in src/api/limits.py\n• 3 new tests — all 8 passing", "2026-10-21T18:13:00+00:00"),
            ),
        )

        val launchOptions = LaunchOptions(
            groups = listOf(
                LaunchGroup("session", "Session", exclusive = true, required = true, options = listOf(
                    LaunchOption("session_new", "New session"), LaunchOption("session_continue", "Continue last in directory"),
                    LaunchOption("session_resume", "Resume selected…"), LaunchOption("session_from_pr", "From pull request…"))),
                LaunchGroup("session_extra", "", exclusive = false, required = false,
                    options = listOf(LaunchOption("fork", "As a copy (fork)"))),
                LaunchGroup("permissions", "Permissions", exclusive = true, required = true, color = "#d78787", options = listOf(
                    LaunchOption("perm_skip", "Bypass permissions"), LaunchOption("perm_accept_edits", "Accept edits"),
                    LaunchOption("perm_plan", "Plan"))),
                LaunchGroup("model", "Model", exclusive = true, required = false, color = "#5f87ff", options = listOf(
                    LaunchOption("model_opus", "Opus"), LaunchOption("model_sonnet", "Sonnet"),
                    LaunchOption("model_haiku", "Haiku"), LaunchOption("model_fable", "Fable"))),
                LaunchGroup("plugins", "Plugins", exclusive = false, required = false,
                    options = listOf(LaunchOption("plugins_select", "Only selected plugins (predictable behaviour)"))),
                LaunchGroup("agent", "Agent", exclusive = false, required = false,
                    options = listOf(LaunchOption("agent_select", "Whole conversation as one agent"))),
            ),
            default = listOf("session_new", "perm_skip"),
        )
    }
}

/** The same screens in Czech (ccc's texts in them stay as the data has them). */
@Config(sdk = [35], qualifiers = "cs-w411dp-h891dp-xxhdpi")
class ScreenshotsCzechTest : ScreenshotsTest() {
    override val locale = "cs"
}
