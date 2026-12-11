package io.github.icenux.ccc.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import io.github.icenux.ccc.data.SavedServer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.ui.theme.CccColors
import kotlinx.coroutines.delay

/** The four places of the bottom bar. More opens the menu (a window over the screen, #82). */
enum class Dest { DASHBOARD, CHATS, ANALYTICS, MORE }

/** Which place of the bottom bar a screen belongs to (the lit one). */
fun destOf(screen: Screen, tab: HomeTab): Dest = when (screen) {
    Screen.Conversations -> when (tab) {
        HomeTab.DASHBOARD -> Dest.DASHBOARD
        HomeTab.CONVERSATIONS, HomeTab.ARCHIVE -> Dest.CHATS
        HomeTab.TASKS, HomeTab.SESSIONS -> Dest.MORE
    }
    is Screen.Conversation, is Screen.ConversationDetail, is Screen.SubagentRunDetail -> Dest.CHATS
    Screen.Analytics -> Dest.ANALYTICS
    else -> Dest.MORE
}

/** Screens that carry the bottom bar: the others (the chat with its message field, sheets, sign-in) use the whole screen. */
fun hasBottomBar(screen: Screen): Boolean = when (screen) {
    Screen.Conversations, is Screen.ConversationDetail, is Screen.Agents,
    is Screen.SubagentRunDetail,
    Screen.Routines, Screen.Subagents, Screen.Notes, Screen.NotesArchive, Screen.Analytics, Screen.CccSettings, Screen.Approvals,
    Screen.Pipelines, is Screen.Pipeline, is Screen.PipelineRun -> true
    else -> false
}

/** What the side menu shows besides the list of places. */
class ShellState(
    val screen: Screen,
    val home: HomeState,
    val server: String,
    val liveSessions: Int?,
    /** A swipe goes between the places of the bottom bar (#81). */
    val swipeTabs: Boolean = false,
    /** Every ccc this phone is signed in to (#80): the menu's top switches between them. */
    val servers: List<SavedServer> = emptyList(),
)

/**
 * A screen with something unsaved in it (a note in its editor) says so here: the bottom bar and the menu then go
 * elsewhere only through [ask], which lets the person save or discard first — a tap on the bar went away at once and
 * threw the text away, past the editor's own question (which only Back and its arrow asked).
 */
class LeaveGuard {
    /** Set by the screen that has something to lose: it calls the given "go on" itself, at once or after its question. */
    var ask: ((proceed: () -> Unit) -> Unit)? = null

    fun leave(proceed: () -> Unit) = ask?.invoke(proceed) ?: proceed()
}

/** The shell's [LeaveGuard] for the screen inside it (null outside a shell: previews, tests of a screen alone). */
val LocalLeaveGuard = androidx.compose.runtime.staticCompositionLocalOf<LeaveGuard?> { null }

class ShellActions(
    val tab: (HomeTab) -> Unit,
    val screen: (Screen) -> Unit,
    val switchServer: (SavedServer) -> Unit = {},
    val addServer: () -> Unit = {},
)

/**
 * Around every screen: the bottom bar and the menu. The menu has no edge to pull it out from (#82): only "More" in the
 * bottom bar opens it, as a window over the screen; a tap beside it, Back or a choice closes it.
 * The screens inside keep their own Scaffold; the bar's room is taken away from their insets here.
 */
@Composable
fun AppShell(state: ShellState, actions: ShellActions, content: @Composable () -> Unit) {
    var menu by rememberSaveable { mutableStateOf(false) }
    val bar = hasBottomBar(state.screen)
    // Everywhere the bar and the menu lead goes through the guard: a screen with unsaved text asks first.
    val guard = remember { LeaveGuard() }
    val guarded = ShellActions(
        tab = { guard.leave { actions.tab(it) } },
        screen = { guard.leave { actions.screen(it) } },
        switchServer = { guard.leave { actions.switchServer(it) } },
        addServer = { guard.leave { actions.addServer() } },
    )
    val selected = destOf(state.screen, state.home.tab)
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val go: (Dest) -> Unit = { dest ->
        when (dest) {
            Dest.DASHBOARD -> guarded.tab(HomeTab.DASHBOARD)
            Dest.CHATS -> guarded.tab(HomeTab.CONVERSATIONS)
            Dest.ANALYTICS -> guarded.screen(Screen.Analytics)
            Dest.MORE -> {
                // The keyboard goes away under the window.
                keyboard?.hide()
                focus.clearFocus()
                menu = true
            }
        }
    }
    // Only the places themselves (not a conversation or a tool opened from them) go to the next one by a swipe.
    val swipeable = state.swipeTabs && bar && selected != Dest.MORE &&
        (state.screen == Screen.Conversations || state.screen == Screen.Analytics)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .then(if (bar) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)
                    .then(if (swipeable) Modifier.swipeBetween(selected, go, state.home.me.admin) else Modifier),
            ) { androidx.compose.runtime.CompositionLocalProvider(LocalLeaveGuard provides guard) { content() } }
            if (bar) {
                CccBottomBar(if (menu) Dest.MORE else selected, go, state.home.me.admin)
            }
        }
        if (menu && state.screen != Screen.Setup) {
            MenuWindow(state, guarded, onClose = { menu = false }) { choice ->
                menu = false
                choice(guarded)
            }
        }
    }
}

/**
 * The place next to [selected] in the bottom bar's order for a swipe of [dx] pixels: a swipe left goes right
 * (Dashboard → Chats → Analytics), a swipe right goes back. The menu is never pulled out by a swipe (#82): it opens by
 * "More". Null for a swipe shorter than [threshold] or past the first / last place.
 */
internal fun swipeTarget(selected: Dest, dx: Float, threshold: Float, admin: Boolean = true): Dest? {
    val order = Dest.entries.filter { it != Dest.MORE && (admin || it != Dest.ANALYTICS) }
    val i = order.indexOf(selected)
    return when {
        i < 0 -> null
        dx <= -threshold -> order.getOrNull(i + 1)
        dx >= threshold -> order.getOrNull(i - 1)
        else -> null
    }
}

/** Where a swipe of [dx] goes from tab [current] of [count]: left to the next, right to the previous; null at an end or when short. */
internal fun swipeTab(current: Int, count: Int, dx: Float, threshold: Float): Int? = when {
    dx <= -threshold -> (current + 1).takeIf { it < count }
    dx >= threshold -> (current - 1).takeIf { it >= 0 }
    else -> null
}

/** A horizontal swipe over the content goes to the next / previous tab of a screen with tabs (#108); a field or row that drags sideways keeps its own. */
fun Modifier.swipeTabs(current: Int, count: Int, onTab: (Int) -> Unit): Modifier = composed {
    val tab by rememberUpdatedState(current)
    val go by rememberUpdatedState(onTab)
    pointerInput(count) {
        val threshold = 64.dp.toPx()
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragCancel = { total = 0f },
            onDragEnd = { swipeTab(tab, count, total, threshold)?.let(go) },
        ) { change, dx ->
            change.consume()
            total += dx
        }
    }
}

/** A horizontal swipe over the content goes to the next / previous place; a row that scrolls sideways keeps its own swipes. */
private fun Modifier.swipeBetween(selected: Dest, onGo: (Dest) -> Unit, admin: Boolean): Modifier = composed {
    val current by rememberUpdatedState(selected)
    val isAdmin by rememberUpdatedState(admin)
    val go by rememberUpdatedState(onGo)
    pointerInput(Unit) {
        val threshold = 64.dp.toPx()
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragCancel = { total = 0f },
            onDragEnd = { swipeTarget(current, total, threshold, isAdmin)?.let(go) },
        ) { change, dx ->
            change.consume()
            total += dx
        }
    }
}

// --- bottom bar -------------------------------------------------------------------------------------------------

private class NavItem(val dest: Dest, val icon: ImageVector, val label: Int)

private val NAV = listOf(
    NavItem(Dest.DASHBOARD, HudIcons.Dashboard, R.string.nav_dashboard),
    NavItem(Dest.CHATS, HudIcons.Chats, R.string.nav_chats),
    NavItem(Dest.ANALYTICS, HudIcons.Analytics, R.string.analytics),
    NavItem(Dest.MORE, HudIcons.More, R.string.more),
)

@Composable
fun CccBottomBar(selected: Dest, onSelect: (Dest) -> Unit, admin: Boolean = true) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(60.dp)
            .glowRect(CccColors.Cyan, corner = 8.dp, spread = 8.dp, alpha = 0.10f)
            .clip(shape)
            .background(CccColors.Surface, shape)
            .border(1.dp, CccColors.Line, shape),
    ) {
        // A restricted device (Icenux/ccc_TUI#364) has no Analytics: ccc's numbers are all the projects'.
        val items = NAV.filter { admin || it.dest != Dest.ANALYTICS }
        BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
            val cell = maxWidth / items.size
            val index = items.indexOfFirst { it.dest == selected }.coerceAtLeast(0)
            // The light that slides to the chosen place.
            val x by animateDpAsState(cell * index, tween(260, easing = FastOutSlowInEasing), label = "nav-indicator")
            Box(
                Modifier
                    .offset(x = x)
                    .width(cell)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(CccColors.CyanSoft)
                    .drawBehind {
                        drawRect(CccColors.Cyan, size = androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx()))
                    },
            )
            Row(Modifier.fillMaxSize()) {
                items.forEach { item ->
                    val on = item.dest == selected
                    val tint by androidx.compose.animation.animateColorAsState(
                        if (on) CccColors.Cyan else CccColors.Faint, tween(200), label = "nav-tint",
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onSelect(item.dest) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(item.icon, null, Modifier.size(22.dp), tint = tint)
                        Spacer(Modifier.height(3.dp))
                        Text(stringResource(item.label), style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                    }
                }
            }
        }
    }
}

// --- the side menu ----------------------------------------------------------------------------------------------

private class MenuEntry(
    val icon: ImageVector,
    val label: String,
    val tint: Color,
    val selected: Boolean,
    val badge: String? = null,
    val badgeColor: Color = CccColors.Dim,
    val go: (ShellActions) -> Unit,
)

/** The menu (#82): a window rising over the screen above the bottom bar, its "More" end; the screen stays under it. */
@Composable
private fun MenuWindow(state: ShellState, actions: ShellActions, onClose: () -> Unit, onGo: (((ShellActions) -> Unit)) -> Unit) {
    val home = state.home
    val onMain = state.screen == Screen.Conversations
    val screen = state.screen
    val pink = Color(0xFFFF6B9A)
    val admin = home.me.admin  // a restricted device (Icenux/ccc_TUI#364) has none of ccc's own places
    val places = listOfNotNull(
        MenuEntry(HudIcons.Shield, stringResource(R.string.approvals), CccColors.Red, screen == Screen.Approvals,
            home.permissions.size.takeIf { it > 0 }?.toString(), CccColors.Red) { it.screen(Screen.Approvals) },
        MenuEntry(HudIcons.Tasks, stringResource(R.string.tasks_and_routines), CccColors.Amber, onMain && home.tab == HomeTab.TASKS,
            home.conversations.sumOf { it.pending }.takeIf { it > 0 }?.toString()) { it.tab(HomeTab.TASKS) },
        MenuEntry(HudIcons.Archive, stringResource(R.string.archive_conversations), CccColors.Dim, onMain && home.tab == HomeTab.ARCHIVE,
            home.archived.size.takeIf { it > 0 }?.toString()) { it.tab(HomeTab.ARCHIVE) },
        MenuEntry(HudIcons.Archive, stringResource(R.string.archive_notes), CccColors.Dim, screen == Screen.NotesArchive) {
            it.screen(Screen.NotesArchive)
        }.takeIf { admin },
        MenuEntry(HudIcons.Helper, stringResource(R.string.subagents), CccColors.Claude, screen == Screen.Subagents) { it.screen(Screen.Subagents) }
            .takeIf { admin },
        MenuEntry(HudIcons.Notes, stringResource(R.string.notes), CccColors.Waiting, screen == Screen.Notes) { it.screen(Screen.Notes) }
            .takeIf { admin },
        MenuEntry(HudIcons.Bolt, stringResource(R.string.pipelines), CccColors.Cyan,
            screen == Screen.Pipelines || screen is Screen.Pipeline || screen is Screen.PipelineRun) { it.screen(Screen.Pipelines) }
            .takeIf { admin },
        MenuEntry(HudIcons.Live, stringResource(R.string.live_sessions), pink, onMain && home.tab == HomeTab.SESSIONS,
            state.liveSessions?.takeIf { it > 0 }?.toString()) { it.tab(HomeTab.SESSIONS) }.takeIf { admin },
    )
    val system = listOfNotNull(
        // A restricted device too: its settings are the app's own (language, notifications, connection).
        MenuEntry(HudIcons.Sliders, stringResource(R.string.ccc_settings), CccColors.Faint, screen == Screen.CccSettings) { it.screen(Screen.CccSettings) },
    )
    androidx.activity.compose.BackHandler(onBack = onClose)
    FloatingWindow(
        onClose, Alignment.BottomEnd,
        // Above the bottom bar (60 dp and its margins), at the "More" end.
        place = Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 84.dp, top = 12.dp).statusBarsPadding(),
        scrim = Color.Black.copy(alpha = 0.5f),
        enter = androidx.compose.animation.slideInVertically { it / 4 } + androidx.compose.animation.fadeIn() +
            androidx.compose.animation.scaleIn(initialScale = 0.92f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)),
    ) { inside ->
        HudPanel(
            Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.82f).dp)
                .then(inside),
            accent = CccColors.Cyan,
            brackets = false,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                MenuHeader(state, actions, onClose)
                var index = 0
                Caption(stringResource(R.string.menu_section_ccc), Modifier.padding(start = 8.dp, top = 16.dp, bottom = 6.dp))
                places.forEach { entry -> MenuRow(entry, index++, big = true) { onGo(entry.go) } }
                Caption(stringResource(R.string.menu_section_system), Modifier.padding(start = 8.dp, top = 16.dp, bottom = 6.dp))
                system.forEach { entry -> MenuRow(entry, index++, big = false) { onGo(entry.go) } }
                Spacer(Modifier.height(8.dp))
                MenuFooter(state)
            }
        }
    }
}

@Composable
private fun MenuHeader(state: ShellState, actions: ShellActions, onClose: () -> Unit) {
    val host = remember(state.server) { SavedServer(state.server, "").label }
    var choosing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            // The ccc in use; a tap lists the others this phone is signed in to, and adds one (#80).
            Box {
                Row(
                    Modifier.clip(RoundedCornerShape(6.dp)).clickable { choosing = true }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(host, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = CccColors.Text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.servers), tint = CccColors.Dim)
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    state.servers.forEach { saved ->
                        val active = saved.sameAs(state.server)
                        DropdownMenuItem(
                            text = { Text(saved.label, color = if (active) CccColors.Cyan else CccColors.Text) },
                            leadingIcon = { if (active) Icon(Icons.Filled.Check, null, tint = CccColors.Cyan) },
                            onClick = { choosing = false; if (!active) { onClose(); actions.switchServer(saved) } },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.server_add)) },
                        leadingIcon = { Icon(Icons.Filled.Add, null, tint = CccColors.Dim) },
                        onClick = { choosing = false; onClose(); actions.addServer() },
                    )
                }
            }
        }
        FrameIconButton(onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close), tint = CccColors.Dim) }
    }
}

@Composable
private fun MenuRow(entry: MenuEntry, index: Int, big: Boolean, onClick: () -> Unit) {
    // The entries jump in one after another (30 ms apart) each time the menu opens.
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 30L)
        shown.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
    }
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = shown.value
                translationY = (1f - shown.value) * 12.dp.toPx()
            }
            .padding(vertical = if (big) 2.dp else 0.dp)
            .clip(shape)
            .then(if (entry.selected) Modifier.background(CccColors.CyanSoft, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = if (big) 10.dp else 8.dp, vertical = if (big) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (big) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (entry.selected) Color.Transparent else entry.tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(entry.icon, null, Modifier.size(22.dp), tint = if (entry.selected) CccColors.Cyan else entry.tint) }
        } else {
            Icon(entry.icon, null, Modifier.size(22.dp), tint = entry.tint)
        }
        Spacer(Modifier.width(if (big) 14.dp else 16.dp))
        Text(
            entry.label,
            Modifier.weight(1f),
            style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            color = if (entry.selected) CccColors.Cyan else if (big) CccColors.Text else CccColors.Dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (entry.badge != null) {
            CccChip(entry.badge, color = entry.badgeColor, filled = entry.badgeColor == CccColors.Red)
        } else {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = CccColors.Faint)
        }
    }
}

@Composable
private fun MenuFooter(state: ShellState) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.home.usage?.let { usage ->
            HudPanel(brackets = false, glow = true, contentPadding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Caption(stringResource(R.string.usage_limits), Modifier.weight(1f))
                    Text(
                        stringResource(if (state.home.live) R.string.menu_live else R.string.menu_stale),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.home.live) CccColors.Cyan else CccColors.Faint,
                    )
                }
                Spacer(Modifier.height(8.dp))
                UsageCard(usage)
            }
        }
    }
}
