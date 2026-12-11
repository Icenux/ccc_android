package io.github.icenux.ccc.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ShellTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a swipe left goes to the next place, right to the previous one`() {
        assertEquals(Dest.CHATS, swipeTarget(Dest.DASHBOARD, -100f, 64f))
        assertEquals(Dest.ANALYTICS, swipeTarget(Dest.CHATS, -100f, 64f))
        assertNull(swipeTarget(Dest.ANALYTICS, -100f, 64f))  // the menu opens by "More" only (#82)
        assertEquals(Dest.CHATS, swipeTarget(Dest.ANALYTICS, 100f, 64f))
        assertEquals(Dest.DASHBOARD, swipeTarget(Dest.CHATS, 100f, 64f))
    }

    @Test
    fun `a swipe goes between a screen's tabs, not past its ends (#108)`() {
        assertEquals(1, swipeTab(0, 5, -100f, 64f))
        assertEquals(3, swipeTab(4, 5, 100f, 64f))
        assertNull(swipeTab(4, 5, -100f, 64f))
        assertNull(swipeTab(0, 5, 100f, 64f))
        assertNull(swipeTab(2, 5, 30f, 64f))
    }

    @Test
    fun `with the setting a swipe goes between the settings' tabs (#108)`() {
        val settings = io.github.icenux.ccc.data.CccSettings(language = "auto", groups = "project", continueText = "Go on")
        compose.setContent {
            CccSettingsScreen(settings, emptyList(), androidx.compose.material3.SnackbarHostState(),
                SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}), swipeTabs = true)
        }
        val app = compose.activity
        val label = app.getString(io.github.icenux.ccc.R.string.continue_text)
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText(label).assertExists()
        compose.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText(label).assertDoesNotExist()
    }

    @Test
    fun `a restricted device has no Analytics to swipe to (Icenux ccc_TUI 364)`() {
        assertNull(swipeTarget(Dest.CHATS, -100f, 64f, admin = false))
        assertEquals(Dest.DASHBOARD, swipeTarget(Dest.CHATS, 100f, 64f, admin = false))
    }

    @Test
    fun `a restricted device's menu and bar have none of ccc's own places (Icenux ccc_TUI 364)`() {
        val me = io.github.icenux.ccc.data.Me(admin = false, canCreate = false)
        compose.setContent {
            AppShell(
                ShellState(Screen.Conversations, HomeState(tab = HomeTab.DASHBOARD, me = me), "computer", null),
                ShellActions(tab = {}, screen = {}),
            ) { Box(Modifier.fillMaxSize()) }
        }
        val app = compose.activity
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.analytics)).assertDoesNotExist()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.approvals)).assertExists()
        for (place in listOf(io.github.icenux.ccc.R.string.notes, io.github.icenux.ccc.R.string.subagents,
            io.github.icenux.ccc.R.string.pipelines, io.github.icenux.ccc.R.string.live_sessions)) {
            compose.onNodeWithText(app.getString(place)).assertDoesNotExist()
        }
        // The app's own settings it keeps (language, notifications, connection).
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.ccc_settings)).assertExists()
    }

    @Test
    fun `a restricted device's settings are the app's own, without ccc's (Icenux ccc_TUI 364)`() {
        compose.setContent {
            CccSettingsScreen(null, emptyList(), androidx.compose.material3.SnackbarHostState(),
                SettingsActions({}, { _, _ -> }, {}, { _, _ -> }, {}), admin = false,
                connection = { androidx.compose.material3.Text("connection-card") })
        }
        val app = compose.activity
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.swipe_tabs)).assertExists()
        for (gone in listOf(io.github.icenux.ccc.R.string.settings_queues, io.github.icenux.ccc.R.string.tab_presets,
            io.github.icenux.ccc.R.string.groups_in_list, io.github.icenux.ccc.R.string.save)) {
            compose.onNodeWithText(app.getString(gone)).assertDoesNotExist()
        }
        compose.onAllNodesWithText(app.getString(io.github.icenux.ccc.R.string.settings_notifications)).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.phone_notifications)).assertExists()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.settings_telegram)).assertDoesNotExist()
        compose.onAllNodesWithText(app.getString(io.github.icenux.ccc.R.string.settings_connection)).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("connection-card").assertExists()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.export_folder)).assertDoesNotExist()
    }

    @Test
    fun `no swipe pulls the menu out (#82), a short one does nothing`() {
        assertNull(swipeTarget(Dest.DASHBOARD, 100f, 64f))
        assertNull(swipeTarget(Dest.CHATS, 30f, 64f))
        assertNull(swipeTarget(Dest.CHATS, -30f, 64f))
    }

    private fun shell(swipe: Boolean, tabs: MutableList<HomeTab>, screens: MutableList<Screen>) = compose.setContent {
        AppShell(
            ShellState(Screen.Conversations, HomeState(tab = HomeTab.CONVERSATIONS), "computer", null, swipeTabs = swipe),
            ShellActions(tab = { tabs += it }, screen = { screens += it }),
        ) {
            LazyColumn(Modifier.fillMaxSize().testTag("content")) { items(30) { Text("row $it") } }
        }
    }

    @Test
    fun `with the setting a swipe over the list goes between the places`() {
        val tabs = mutableListOf<HomeTab>()
        val screens = mutableListOf<Screen>()
        shell(true, tabs, screens)
        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf<Screen>(Screen.Analytics), screens)
        compose.onNodeWithTag("content").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(listOf(HomeTab.DASHBOARD), tabs)
    }

    @Test
    fun `without the setting a swipe changes no place`() {
        val tabs = mutableListOf<HomeTab>()
        val screens = mutableListOf<Screen>()
        shell(false, tabs, screens)
        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(emptyList<Screen>(), screens)
        assertEquals(emptyList<HomeTab>(), tabs)
    }

    @Test
    fun `the menu's top switches to another server and adds one (#80)`() {
        val servers = listOf(
            io.github.icenux.ccc.data.SavedServer("computer.tailnet.ts.net", "t1"),
            io.github.icenux.ccc.data.SavedServer("https://workstation.tailnet.ts.net:8443", "t2"),
        )
        val switched = mutableListOf<io.github.icenux.ccc.data.SavedServer>()
        var added = 0
        compose.setContent {
            AppShell(
                ShellState(Screen.Conversations, HomeState(tab = HomeTab.DASHBOARD), "computer.tailnet.ts.net", null, servers = servers),
                ShellActions(tab = {}, screen = {},
                    switchServer = { switched += it }, addServer = { added++ }),
            ) { Box(Modifier.fillMaxSize()) }
        }
        val app = compose.activity
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("computer.tailnet.ts.net").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("workstation.tailnet.ts.net").performClick()
        compose.waitForIdle()
        assertEquals(listOf(servers[1]), switched)

        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("computer.tailnet.ts.net").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.server_add)).performClick()
        compose.waitForIdle()
        assertEquals(1, added)
    }

    @Test
    fun `a screen with unsaved text keeps the bottom bar, which leaves only through its question`() {
        val tabs = mutableListOf<HomeTab>()
        var asked: (() -> Unit)? = null
        compose.setContent {
            AppShell(
                ShellState(Screen.Notes, HomeState(), "computer", null),
                ShellActions(tab = { tabs += it }, screen = {}),
            ) {
                // What a note's editor does while its text is not saved.
                val guard = LocalLeaveGuard.current
                androidx.compose.runtime.DisposableEffect(guard) {
                    guard?.ask = { proceed -> asked = proceed }
                    onDispose { guard?.ask = null }
                }
                Box(Modifier.fillMaxSize())
            }
        }
        compose.onNodeWithText(compose.activity.getString(io.github.icenux.ccc.R.string.nav_dashboard)).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<HomeTab>(), tabs)  // not gone yet: the editor asks "save or discard?"
        asked!!.invoke()  // answered
        assertEquals(listOf(HomeTab.DASHBOARD), tabs)
    }

    @Test
    fun `without anything unsaved the bottom bar goes at once`() {
        var went = 0
        LeaveGuard().leave { went++ }
        assertEquals(1, went)
    }

    @Test
    fun `the notes list keeps the bottom bar`() {
        compose.setContent {
            AppShell(
                ShellState(Screen.Notes, HomeState(), "computer", null),
                ShellActions(tab = {}, screen = {}),
            ) { Box(Modifier.fillMaxSize()) }
        }
        compose.onNodeWithText(compose.activity.getString(io.github.icenux.ccc.R.string.more)).assertExists()
    }

    @Test
    fun `the menu opens by More as a window and closes after a choice (#82)`() {
        val screens = mutableListOf<Screen>()
        compose.setContent {
            AppShell(
                ShellState(Screen.Conversations, HomeState(tab = HomeTab.DASHBOARD), "computer", null),
                ShellActions(tab = {}, screen = { screens += it }),
            ) { Box(Modifier.fillMaxSize().testTag("content")) }
        }
        val app = compose.activity
        // A swipe from the edge pulls nothing out.
        compose.onNodeWithTag("content").performTouchInput { swipeRight(startX = left, endX = right) }
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.notes)).assertDoesNotExist()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.notes)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf<Screen>(Screen.Notes), screens)
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.archive_notes)).assertDoesNotExist()
    }

    @Test
    fun `the menu shows no usage limits, they are in Analytics (#128)`() {
        val usage = io.github.icenux.ccc.data.Usage(io.github.icenux.ccc.data.UsageWindow(40.0), io.github.icenux.ccc.data.UsageWindow(20.0))
        compose.setContent {
            AppShell(
                ShellState(Screen.Conversations, HomeState(tab = HomeTab.DASHBOARD, usage = usage), "computer", null),
                ShellActions(tab = {}, screen = {}),
            ) { Box(Modifier.fillMaxSize()) }
        }
        val app = compose.activity
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.ccc_settings)).assertExists()
        compose.onNodeWithText(app.getString(io.github.icenux.ccc.R.string.usage_limits)).assertDoesNotExist()
    }
}
