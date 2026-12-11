package io.github.icenux.ccc.ui

import io.github.icenux.ccc.ui.theme.CccFonts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Analytics
import io.github.icenux.ccc.data.CccSettings
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.LiveSession
import io.github.icenux.ccc.data.AlertKind
import io.github.icenux.ccc.data.NotifyCategory
import io.github.icenux.ccc.data.PromptPreset
import io.github.icenux.ccc.data.Routine
import io.github.icenux.ccc.data.Routines
import io.github.icenux.ccc.ui.theme.CccColors
import java.time.YearMonth
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun tokens(n: Long): String = "%,d".format(n)

// --- routines --------------------------------------------------------------------------------

/** What the routines screen can do. */
class RoutinesActions(
    val back: () -> Unit,
    /** The callback says whether ccc took it: the dialog closes only then. */
    val save: (Routine, (Boolean) -> Unit) -> Unit,
    val delete: (Int) -> Unit,
    val enable: (Int, Boolean) -> Unit,
    val run: (Int) -> Unit,
)

/** Prompts queued on a schedule (o in ccc). */
@Composable
fun RoutinesScreen(state: Routines?, conversations: List<Conversation>, snackbar: SnackbarHostState, actions: RoutinesActions) {
    var editing by remember { mutableStateOf<Routine?>(null) }
    var deleting by remember { mutableStateOf<Routine?>(null) }
    Scaffold(
        topBar = { HudHeader(stringResource(R.string.routines), null, actions.back) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editing = Routine(0, conversations.firstOrNull()?.id ?: 0, "", "", "", "daily", "09:00") },
                containerColor = CccColors.Claude, contentColor = Color.Black,
            ) { Icon(Icons.Filled.Add, stringResource(R.string.routine_add)) }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            if (state.routines.isEmpty()) {
                item { Text(stringResource(R.string.routines_empty), color = CccColors.Muted, modifier = Modifier.padding(8.dp)) }
            }
            items(state.routines, key = { it.id }) { routine ->
                Section(routine.name) {
                    Text("${routine.schedule} · ${routine.conversation}" + if (routine.fresh) " · ${stringResource(R.string.routine_fresh_short)}" else "",
                        style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    Text(routine.prompt, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    val next = shortTime(routine.nextRunAt)?.takeIf { routine.enabled }
                    Text(listOfNotNull(next?.let { stringResource(R.string.routine_next, it) }, routine.lastStatus.ifEmpty { null })
                        .joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = CccColors.Waiting)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = routine.enabled, onCheckedChange = { actions.enable(routine.id, it) })
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { actions.run(routine.id) }) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.routine_run)) }
                        IconButton(onClick = { editing = routine }) { Icon(Icons.Filled.Edit, stringResource(R.string.edit)) }
                        IconButton(onClick = { deleting = routine }) {
                            Icon(Icons.Filled.Delete, stringResource(R.string.delete), tint = CccColors.Error)
                        }
                    }
                }
            }
        }
    }
    deleting?.let { routine ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.routine_delete_title)) },
            text = { Text(stringResource(R.string.routine_delete_text, routine.name)) },
            confirmButton = {
                TextButton(onClick = { deleting = null; actions.delete(routine.id) }) {
                    Text(stringResource(R.string.delete), color = CccColors.Error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    editing?.let { routine ->
        RoutineDialog(routine, state, conversations, onClose = { editing = null }, onSave = actions.save)
    }
}

@Composable
private fun RoutineDialog(
    routine: Routine,
    state: Routines?,
    conversations: List<Conversation>,
    onClose: () -> Unit,
    onSave: (Routine, (Boolean) -> Unit) -> Unit,
) {
    // It closes once ccc took the routine: refused (a time it cannot read, say), it stays open with what was typed.
    var saving by remember { mutableStateOf(false) }
    var conversation by rememberSaveable { mutableStateOf(routine.conversationId.toString()) }
    var name by rememberSaveable { mutableStateOf(routine.name) }
    var prompt by rememberSaveable { mutableStateOf(routine.prompt) }
    var kind by rememberSaveable { mutableStateOf(routine.kind) }
    var value by rememberSaveable { mutableStateOf(routine.value) }
    var fresh by rememberSaveable { mutableStateOf(routine.fresh) }
    val kinds = state?.kinds.orEmpty()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (routine.id == 0) R.string.routine_add else R.string.routine_edit)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Picker(stringResource(R.string.routine_conversation), conversation, conversations.map { it.id.toString() to it.name }) { conversation = it } }
                item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.name_optional)) }) }
                item { OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), minLines = 3, keyboardOptions = SentenceKeyboard, label = { Text(stringResource(R.string.routine_prompt)) }) }
                item { Picker(stringResource(R.string.routine_when), kind, kinds.map { it.kind to it.label }) { kind = it } }
                item {
                    OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text(kinds.firstOrNull { it.kind == kind }?.hint.orEmpty()) })
                }
                item { CheckLine(stringResource(R.string.routine_fresh), fresh) { fresh = it } }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    saving = true
                    onSave(routine.copy(conversationId = conversation.toIntOrNull() ?: 0, name = name, prompt = prompt, kind = kind, value = value, fresh = fresh)) { ok ->
                        saving = false
                        if (ok) onClose()
                    }
                },
                enabled = prompt.isNotBlank() && conversation.isNotEmpty() && !saving,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

// --- live sessions -------------------------------------------------------------------------------

/** Claude Code sessions running on the computer (s in ccc), a tab of the main screen; a prompt for one is typed in once it's idle. */
@Composable
fun LiveSessionsList(
    sessions: List<LiveSession>?,
    /** The session's id and the prompt; the callback says whether ccc took it (the window closes only then). */
    onPrompt: (String, String, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var target by remember { mutableStateOf<LiveSession?>(null) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (sessions == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@LazyColumn
        }
        item { Text(stringResource(R.string.live_sessions_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted) }
        if (sessions.isEmpty()) item { Text(stringResource(R.string.live_sessions_empty), color = CccColors.Muted) }
        items(sessions, key = { it.sessionId }) { session ->
            Column(Modifier.clickable { target = session }) {
                Section(session.name) {
                    Text(listOfNotNull(session.kindLabel ?: session.kind, session.statusLabel ?: session.status, session.stateLabel ?: session.state).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (session.status == "idle") CccColors.Claude else CccColors.Waiting)
                    Text(session.cwd, fontFamily = CccFonts.Mono, style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                }
            }
        }
    }
    target?.let { session ->
        var prompt by rememberSaveable { mutableStateOf("") }
        var sending by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { target = null },
            title = { Text(session.name) },
            text = { OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), minLines = 4, keyboardOptions = SentenceKeyboard,
                placeholder = { Text(stringResource(R.string.message_hint)) }) },
            confirmButton = {
                TextButton(
                    onClick = {
                        sending = true
                        // Still this session's window: an answer that comes late must not close another one's.
                        onPrompt(session.sessionId, prompt) { ok -> sending = false; if (ok && target?.sessionId == session.sessionId) target = null }
                    },
                    enabled = prompt.isNotBlank() && !sending,
                ) {
                    Text(stringResource(R.string.send))
                }
            },
            dismissButton = { TextButton(onClick = { target = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// --- analytics -----------------------------------------------------------------------------------

/** One month's tokens (a in ccc): per day, per model, per conversation. */
@Composable
fun AnalyticsScreen(
    state: Analytics?,
    usage: io.github.icenux.ccc.data.Usage?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onMonth: (Int, Int) -> Unit,
    onArchive: () -> Unit,
    /** Each account's limits (#109); null: not read (an older ccc), the default account's [usage] alone. */
    accounts: List<io.github.icenux.ccc.data.AccountUsage>? = null,
) {
    Scaffold(
        topBar = { HudHeader(stringResource(R.string.analytics), null, onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!accounts.isNullOrEmpty()) {
                // One panel per account: each has its own plan and limits (#109).
                items(accounts, key = { "usage:" + it.account.name }) { entry ->
                    val name = entry.account.label.ifEmpty { entry.account.name }.ifEmpty { stringResource(R.string.account_inherited) }
                    Section(stringResource(R.string.usage_limits_of, name + if (entry.isDefault) " ★" else "")) {
                        val usage = entry.usage
                        if (usage == null || usage.shown.isEmpty()) {
                            Text(stringResource(R.string.usage_unknown), color = CccColors.Muted, style = MaterialTheme.typography.bodySmall)
                        } else {
                            val plan = usage.planName.ifEmpty { usage.plan.replaceFirstChar { it.uppercase() } }
                            if (plan.isNotEmpty()) Text(plan, style = MaterialTheme.typography.labelMedium, color = CccColors.Dim)
                            UsageCard(usage)
                        }
                    }
                }
            } else usage?.let { item { Section(stringResource(R.string.usage_limits)) { UsageCard(it) } } }
            if (state == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            item {
                val shown = YearMonth.of(state.year, state.month)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { shown.minusMonths(1).let { onMonth(it.year, it.monthValue) } }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.month_previous))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.title, fontWeight = FontWeight.Bold, color = CccColors.Title)
                        Text(stringResource(R.string.tokens_total, tokens(state.total)), style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = { shown.plusMonths(1).let { onMonth(it.year, it.monthValue) } },
                        enabled = shown < YearMonth.now()) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.month_next))
                    }
                }
            }
            item { Section(stringResource(R.string.tokens_per_day)) { DayBars(state) } }
            item {
                Section(stringResource(R.string.tokens_per_model)) {
                    if (state.byModel.isEmpty()) Text(stringResource(R.string.tokens_none), color = CccColors.Muted)
                    val top = state.byModel.maxOfOrNull { it.tokens }?.coerceAtLeast(1) ?: 1
                    state.byModel.forEach { model ->
                        Text("${model.model} · ${tokens(model.tokens)}", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { model.tokens.toFloat() / top }, modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = CccColors.Title, trackColor = CccColors.SurfaceHigh, gapSize = 0.dp, drawStopIndicator = {})
                    }
                }
            }
            item {
                Section(stringResource(R.string.tokens_per_conversation)) {
                    state.byConversation.forEach { c ->
                        Row {
                            Text(c.name + if (c.deleted) " ${stringResource(R.string.deleted)}" else "", Modifier.weight(1f),
                                color = if (c.deleted) CccColors.Muted else Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tokens(c.tokens), fontWeight = FontWeight.Bold)
                        }
                        Text(stringResource(R.string.run_counts, c.success, c.errors, c.rateLimited),
                            style = MaterialTheme.typography.labelSmall, color = CccColors.Muted)
                        HorizontalDivider(color = CccColors.Line)
                    }
                    Text(stringResource(R.string.blocked_minutes, state.blockedMinutes.toString()), style = MaterialTheme.typography.bodySmall)
                    Text(state.reserve?.let { stringResource(R.string.reserve_on, it) } ?: stringResource(R.string.reserve_off),
                        style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                }
            }
            item { CccButton(kind = ButtonKind.SECONDARY, onClick = onArchive) { Text(stringResource(R.string.archive_months)) } }
        }
    }
}

@Composable
private fun DayBars(state: Analytics) {
    val days = YearMonth.of(state.year, state.month).lengthOfMonth()
    val byDay = state.byDay.associate { it.day.takeLast(2).toInt() to it.tokens }
    val top = (byDay.values.maxOrNull() ?: 0L).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(96.dp)) {
        val slot = size.width / days
        for (day in 1..days) {
            val value = byDay[day] ?: 0L
            val h = size.height * value / top
            drawRect(
                color = if (value > 0) CccColors.Title else CccColors.SurfaceHigh,
                topLeft = Offset((day - 1) * slot + slot * 0.15f, size.height - h.coerceAtLeast(2f)),
                size = Size(slot * 0.7f, h.coerceAtLeast(2f)),
            )
        }
    }
    Row {
        Text("1", style = MaterialTheme.typography.labelSmall, color = CccColors.Muted)
        Spacer(Modifier.weight(1f))
        Text(days.toString(), style = MaterialTheme.typography.labelSmall, color = CccColors.Muted)
    }
}

// --- ccc's settings ----------------------------------------------------------------------------------

/** What ccc's settings screen can do. */
class SettingsActions(
    val back: () -> Unit,
    /** The changed values; the callback says whether ccc took them. */
    val save: (Map<String, JsonElement>, (Boolean) -> Unit) -> Unit,
    val action: (String) -> Unit,
    /** Save the whole list; the callback says whether ccc took it. */
    val savePresets: (List<PromptPreset>, (Boolean) -> Unit) -> Unit,
    val deleteLaunchPreset: (String) -> Unit,
    val notifications: (Boolean) -> Unit = {},
    val alertKinds: (Set<String>) -> Unit = {},
    val persistent: (Boolean) -> Unit = {},
    val effects: (Boolean) -> Unit = {},
    val enterSends: (Boolean) -> Unit = {},
    val swipeTabs: (Boolean) -> Unit = {},
)

/** ccc's own settings (Ctrl+P in ccc) — the same choices; secrets only as set / not set. */
@Composable
fun CccSettingsScreen(
    state: CccSettings?,
    presets: List<PromptPreset>,
    snackbar: SnackbarHostState,
    actions: SettingsActions,
    initialTab: Int = 0,
    language: String = "",
    onLanguage: (String) -> Unit = {},
    notifications: Boolean = false,
    alertKinds: Set<String> = AlertKind.DEFAULT,
    persistent: Boolean = false,
    effects: Boolean = true,
    enterSends: Boolean = false,
    swipeTabs: Boolean = false,
    /** A restricted device (Icenux/ccc_TUI#364) may not read nor change ccc's settings: it gets only the app's own. */
    admin: Boolean = true,
    connection: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = { HudHeader(stringResource(R.string.ccc_settings), null, actions.back) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // A restricted device's form stays empty and is never sent: none of its fields are shown.
        val state = state ?: if (!admin) CccSettings(language = "", groups = "") else {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(padding))
            return@Scaffold
        }
        // The computer's language and look (the TUI's) are not set here: the app has its own language choice.
        // Each field starts anew only when its own value changed on the computer (after Save it is what was typed):
        // keyed by the whole state, any news from ccc — a test message sent, the app coming back to the
        // foreground — threw away everything typed and not saved yet.
        var groups by rememberSaveable(state.groups) { mutableStateOf(state.groups) }
        var continueText by rememberSaveable(state.continueText) { mutableStateOf(state.continueText) }
        var reserve by rememberSaveable(state.usageReserve) { mutableStateOf(state.usageReserve?.toString() ?: "") }
        var switchAtLimit by rememberSaveable(state.switchAtLimit) { mutableStateOf(state.switchAtLimit == true) }
        var reviewModel by rememberSaveable(state.reviewModel) { mutableStateOf(state.reviewModel) }
        var exportFolder by rememberSaveable(state.exportFolder) { mutableStateOf(state.exportFolder) }
        var exportSend by rememberSaveable(state.exportSend) { mutableStateOf(state.exportSend) }
        var archiveFolder by rememberSaveable(state.archiveFolder) { mutableStateOf(state.archiveFolder) }
        var chat by rememberSaveable(state.telegram.chat) { mutableStateOf(state.telegram.chat) }
        // The secrets are never sent back: typed ones stay in the form until they are saved.
        // The two secrets: the secure field keeps its text itself.
        val token = rememberTextFieldState()
        val webhook = rememberTextFieldState()
        // What each service is told: the keys of the ticked categories, kept in the form until Save.
        var telegramOn by rememberSaveable(state.notifyTelegram) { mutableStateOf(state.notifyTelegram.filterValues { it }.keys.joinToString(",")) }
        var discordOn by rememberSaveable(state.notifyDiscord) { mutableStateOf(state.notifyDiscord.filterValues { it }.keys.joinToString(",")) }
        var choosing by rememberSaveable { mutableStateOf("") }
        val save = {
            actions.save(buildMap {
                put("groups", JsonPrimitive(groups))
                put("continue_text", JsonPrimitive(continueText))
                put("usage_reserve", reserve.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonNull)
                // An older ccc doesn't have it (null): nothing is sent, as nothing is shown.
                if (state.switchAtLimit != null) put("switch_at_limit", JsonPrimitive(switchAtLimit))
                put("review_model", JsonPrimitive(reviewModel))
                put("export_folder", JsonPrimitive(exportFolder))
                put("export_send", JsonPrimitive(exportSend))
                put("archive_folder", JsonPrimitive(archiveFolder))
                put("telegram_chat", JsonPrimitive(chat))
                if (token.text.isNotBlank()) put("telegram_token", JsonPrimitive(token.text.toString()))
                if (webhook.text.isNotBlank()) put("discord_webhook", JsonPrimitive(webhook.text.toString()))
                put("notify_telegram", notifyJson(state.notifyCategories, telegramOn))
                put("notify_discord", notifyJson(state.notifyCategories, discordOn))
            }) { saved ->
                // Saved: the secrets' fields are empty again and say so (refused, what was typed stays).
                if (saved) { token.clearText(); webhook.clearText() }
            }
        }
        val off = stringResource(R.string.off)
        // One tab per kind of setting, so each is found in one place; the values of all the tabs are
        // kept together and one Save (on the tabs that have fields) sends them.
        var tab by rememberSaveable { mutableIntStateOf(initialTab) }
        // A restricted device: the app's language and switches, this phone's notifications, the connection.
        val tabs = if (admin) listOf(R.string.settings_general, R.string.settings_queues, R.string.settings_notifications,
            R.string.tab_presets, R.string.settings_connection)
        else listOf(R.string.settings_general, R.string.settings_notifications, R.string.settings_connection)
        val shown = tab.coerceIn(0, tabs.lastIndex)
        val current = tabs[shown]
        if (choosing != "") {
            val on = if (choosing == "telegram") telegramOn else discordOn
            NotifyCategoriesDialog(
                title = stringResource(if (choosing == "telegram") R.string.settings_telegram else R.string.settings_discord),
                categories = state.notifyCategories, ticked = on.split(",").filter { it.isNotEmpty() }.toSet(),
                onDone = { keys ->
                    if (choosing == "telegram") telegramOn = keys.joinToString(",") else discordOn = keys.joinToString(",")
                    choosing = ""
                },
                onDismiss = { choosing = "" },
            )
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
        SecondaryScrollableTabRow(selectedTabIndex = shown, edgePadding = 12.dp, containerColor = CccColors.Background) {
            tabs.forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label)) })
            }
        }
        // With the app's swipe setting the tabs go by a swipe too, as the main places do (#108).
        LazyColumn(Modifier.fillMaxSize().then(if (swipeTabs) Modifier.swipeTabs(shown, tabs.size) { tab = it } else Modifier),
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current == R.string.settings_general) item {
                Section(stringResource(R.string.settings_general)) {
                    // The app's own language (not the computer's): applies at once, apart from Save.
                    LanguageChoice(language, onLanguage)
                    NotificationsSwitch(stringResource(R.string.notifications_on_short), notifications, actions.notifications)
                    SettingsSwitch(stringResource(R.string.menu_effects), effects, actions.effects)
                    SettingsSwitch(stringResource(R.string.enter_sends), enterSends, actions.enterSends)
                    SettingsSwitch(stringResource(R.string.swipe_tabs), swipeTabs, actions.swipeTabs)
                    if (admin) Picker(stringResource(R.string.groups_in_list), groups, state.groupsChoices.map { it.value to it.label }) { groups = it }
                }
            }
            if (current == R.string.settings_queues) item {
                Section(stringResource(R.string.settings_queues)) {
                    OutlinedTextField(continueText, { continueText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.continue_text)) })
                    Picker(stringResource(R.string.usage_reserve), reserve, listOf("" to off) + state.reserveChoices.map { "$it" to "$it %" }) { reserve = it }
                    Picker(stringResource(R.string.review_model), reviewModel, state.reviewModels.map { it.value to it.label }) { reviewModel = it }
                    if (state.switchAtLimit != null) {
                        SettingsSwitch(stringResource(R.string.switch_at_limit), switchAtLimit) { switchAtLimit = it }
                        Text(stringResource(R.string.switch_at_limit_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    }
                }
            }
            if (current == R.string.settings_notifications) item {
                Section(stringResource(R.string.phone_notifications)) {
                    // All of this phone's notifications in one place (#111): they were on the connection screen too.
                    Text(stringResource(R.string.notifications_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    NotificationsSwitch(stringResource(R.string.notifications_on_short), notifications, actions.notifications)
                    Text(stringResource(R.string.alert_kinds_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    listOf(
                        AlertKind.APPROVAL to R.string.alert_kind_approval,
                        AlertKind.DONE to R.string.alert_kind_done,
                        AlertKind.ERROR to R.string.alert_kind_error,
                        AlertKind.LIMIT to R.string.alert_kind_limit,
                        AlertKind.UPDATE to R.string.alert_kind_update,
                    ).forEach { (key, label) ->
                        SettingsSwitch(stringResource(label), key in alertKinds) { on ->
                            actions.alertKinds(if (on) alertKinds + key else alertKinds - key)
                        }
                    }
                    SettingsSwitch(stringResource(R.string.persistent_notification), persistent, actions.persistent)
                    Text(stringResource(R.string.persistent_notification_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    CccButton(kind = ButtonKind.SECONDARY, onClick = { context.startActivity(notificationSettingsIntent(context)) },
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.notification_settings)) }
                    CccButton(kind = ButtonKind.SECONDARY, modifier = Modifier.fillMaxWidth(), onClick = {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }) { Text(stringResource(R.string.battery)) }
                }
            }
            if (current == R.string.settings_notifications && admin) item {
                Section(stringResource(R.string.settings_telegram)) {
                    Text(stringResource(if (state.telegram.on) R.string.on else R.string.telegram_off_hint),
                        color = if (state.telegram.on) CccColors.Claude else CccColors.Waiting, style = MaterialTheme.typography.bodySmall)
                    OutlinedSecureTextField(token, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.telegram_token)) },
                        placeholder = { Text(stringResource(if (state.telegram.tokenSet) R.string.secret_saved else R.string.telegram_token_hint)) })
                    OutlinedTextField(chat, { chat = it }, Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(R.string.telegram_chat)) })
                    Row {
                        TextButton(onClick = { actions.action("telegram-test") }) { Text(stringResource(R.string.send_test)) }
                        TextButton(onClick = { choosing = "telegram" }) { Text(stringResource(R.string.choose_messages)) }
                    }
                    // Apart from the two above and in the middle, so it isn't pressed by mistake (#85).
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { actions.action("telegram-off") }) { Text(stringResource(R.string.turn_off), color = CccColors.Error) }
                    }
                }
            }
            if (current == R.string.settings_notifications && admin) item {
                Section(stringResource(R.string.settings_discord)) {
                    Text(stringResource(if (state.discord.on) R.string.on else R.string.discord_off_hint),
                        color = if (state.discord.on) CccColors.Claude else CccColors.Waiting, style = MaterialTheme.typography.bodySmall)
                    OutlinedSecureTextField(webhook, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.discord_webhook)) },
                        placeholder = { Text(stringResource(if (state.discord.on) R.string.secret_saved else R.string.discord_webhook_hint)) })
                    Row {
                        TextButton(onClick = { actions.action("discord-test") }) { Text(stringResource(R.string.send_test)) }
                        TextButton(onClick = { choosing = "discord" }) { Text(stringResource(R.string.choose_messages)) }
                    }
                    // Apart from the two above and in the middle, so it isn't pressed by mistake (#85).
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { actions.action("discord-off") }) { Text(stringResource(R.string.turn_off), color = CccColors.Error) }
                    }
                }
            }
            if (current == R.string.settings_connection && admin) item {
                Section(stringResource(R.string.settings_folders)) {
                    OutlinedTextField(exportFolder, { exportFolder = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.export_folder)) })
                    Picker(stringResource(R.string.after_export), exportSend, state.sendChoices.map { it.value to it.label }) { exportSend = it }
                    OutlinedTextField(archiveFolder, { archiveFolder = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.archive_folder)) })
                }
            }
            if (current == R.string.tab_presets) item { PromptPresetsSection(presets, actions.savePresets) }
            if (current == R.string.tab_presets) item {
                Section(stringResource(R.string.launch_presets)) {
                    if (state.launchPresets.isEmpty()) Text(stringResource(R.string.launch_presets_none), color = CccColors.Muted,
                        style = MaterialTheme.typography.bodySmall)
                    state.launchPresets.forEach { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            IconButton(onClick = { actions.deleteLaunchPreset(name) }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.delete), tint = CccColors.Error)
                            }
                        }
                    }
                }
            }
            // The folders above are fields of the same form: their tab has its Save too, before the connection (which
            // is no part of it).
            if (current == R.string.settings_connection && admin) item { SaveButton(save) }
            if (current == R.string.settings_connection) item {
                connection()
            }
            if (admin && current != R.string.tab_presets && current != R.string.settings_connection) item { SaveButton(save) }
        }
        }
    }
}

/** One Save for the whole form, on every tab that has fields of it. */
@Composable
private fun SaveButton(onSave: () -> Unit) {
    CccButton(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
}

/** The preset prompts (Alt+1 … 9 in ccc): each change is saved at once. */
@Composable
private fun PromptPresetsSection(saved: List<PromptPreset>, onSave: (List<PromptPreset>, (Boolean) -> Unit) -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    // The list as changed here, ahead of ccc's answer. Every change sends the whole list, so the next one has to start
    // from this one — started from the list ccc sent before, a second quick tap undid the first (delete A, delete B:
    // A was back). Refused, it is the saved list again.
    var presets by remember(saved) { mutableStateOf(saved) }
    val change = { next: List<PromptPreset>, then: (Boolean) -> Unit ->
        presets = next
        onSave(next) { ok -> if (!ok) presets = saved; then(ok) }
    }
    Section(stringResource(R.string.prompt_presets)) {
        Text(stringResource(R.string.prompt_presets_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
        presets.forEachIndexed { i, preset ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { editing = i }) {
                    Text("${i + 1}. " + (if (preset.sendNow) "⏎ " else "✎ ") + preset.name, fontWeight = FontWeight.Bold)
                    Text(preset.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = CccColors.Muted)
                }
                IconButton(onClick = { change(presets.toMutableList().apply { add(i - 1, removeAt(i)) }) {} }, enabled = i > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up))
                }
                IconButton(onClick = { change(presets.toMutableList().apply { add(i + 1, removeAt(i)) }) {} }, enabled = i < presets.lastIndex) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down))
                }
                IconButton(onClick = { change(presets.filterIndexed { j, _ -> j != i }) {} }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.delete), tint = CccColors.Error)
                }
            }
        }
        if (presets.size < 9) CccButton(kind = ButtonKind.SECONDARY, onClick = { editing = -1 }) { Text(stringResource(R.string.add)) }
    }
    editing?.let { index ->
        val preset = presets.getOrNull(index)
        var name by rememberSaveable(index) { mutableStateOf(preset?.name.orEmpty()) }
        var text by rememberSaveable(index) { mutableStateOf(preset?.text.orEmpty()) }
        var sendNow by rememberSaveable(index) { mutableStateOf(preset?.sendNow ?: false) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.prompt_presets)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.name)) })
                    OutlinedTextField(text, { text = it }, minLines = 3, keyboardOptions = SentenceKeyboard, label = { Text(stringResource(R.string.text)) })
                    CheckLine(stringResource(if (sendNow) R.string.send_now else R.string.send_now_off), sendNow) { sendNow = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val edited = PromptPreset(index + 1, name.trim(), text.trim(), sendNow)
                    saving = true
                    // The dialog closes once ccc took it: refused, it stays open with what was typed.
                    change(if (preset == null) presets + edited else presets.mapIndexed { j, p -> if (j == index) edited else p }) { ok ->
                        saving = false
                        if (ok) editing = null
                    }
                }, enabled = name.isNotBlank() && text.isNotBlank() && !saving) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The categories as the settings call wants them: every one, ticked or not. */
private fun notifyJson(categories: List<NotifyCategory>, on: String): JsonObject {
    val ticked = on.split(",").filter { it.isNotEmpty() }.toSet()
    return JsonObject(categories.associate { it.key to JsonPrimitive(it.key in ticked) })
}

/** Which messages one service gets — a tick for each kind; applied to the form, saved with Save. */
@Composable
private fun NotifyCategoriesDialog(
    title: String,
    categories: List<NotifyCategory>,
    ticked: Set<String>,
    onDone: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(ticked) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(categories) { category ->
                    Column(Modifier.padding(bottom = 6.dp)) {
                        CheckLine(category.label, category.key in chosen) { on ->
                            chosen = if (on) chosen + category.key else chosen - category.key
                        }
                        Text(category.hint, Modifier.padding(start = 48.dp), color = CccColors.Muted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(chosen) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A phone-only on/off choice in the settings (applies at once, apart from Save). */
@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SwitchRow(label, checked, style = MaterialTheme.typography.bodyMedium, color = Color.Unspecified, onChange = onChange)

/** The app's notifications on / off: Android 13+ asks first whether the app may notify; refused, the system's settings open. */
@Composable
private fun NotificationsSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // No one to ask through (a preview, a context of another language without its activity): the switch alone.
    val ask = if (androidx.activity.compose.LocalActivityResultRegistryOwner.current == null) null
    else androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) onChange(true) else context.startActivity(notificationSettingsIntent(context)) }
    SettingsSwitch(label, checked) { on ->
        val allowed = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (on && !allowed && ask != null) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else onChange(on)
    }
}
