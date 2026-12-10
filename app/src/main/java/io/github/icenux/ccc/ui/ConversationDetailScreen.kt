package io.github.icenux.ccc.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Account
import io.github.icenux.ccc.data.Accounts
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.Overview
import io.github.icenux.ccc.data.Permission
import io.github.icenux.ccc.data.shortPath
import io.github.icenux.ccc.ui.theme.CccColors

class DetailActions(
    val back: () -> Unit,
    val chat: () -> Unit,
    val goal: () -> Unit,
    val openRun: (io.github.icenux.ccc.data.SubagentRun) -> Unit,
    val decide: (Permission, String, (Boolean) -> Unit) -> Unit,
    /** The queue page (#83). */
    val tasks: TasksActions,
    /** The page shown now: going back to the overview comes back to it. */
    val pageShown: (Int) -> Unit = {},
    /** Move it to another Claude account (ccc #416); the callback says whether ccc took it. */
    val moveToAccount: (String, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
)

/** The pages of a conversation's overview, one beside the other (#83, #86): a swipe goes between them. */
internal const val PAGE_CONVERSATION = 0
internal const val PAGE_QUEUE = 1
internal const val PAGE_SUBAGENTS = 2
private const val PAGES = 3

/**
 * A conversation at a glance: its state and numbers, what waits for you and what changed; beside it (a swipe
 * or the Queue tab) its task queue.
 */
@Composable
fun ConversationDetailScreen(
    conversation: Conversation?,
    permissions: List<Permission>,
    overview: Overview?,
    subagentRuns: io.github.icenux.ccc.data.SubagentRuns?,
    tasks: io.github.icenux.ccc.data.Tasks?,
    runs: RunsState?,
    snackbar: SnackbarHostState,
    actions: DetailActions,
    firstPage: Int = PAGE_CONVERSATION,
    /** The accounts it can move to (ccc #416); null: not loaded or an older ccc — then the choice isn't offered. */
    accounts: Accounts? = null,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            HudHeader(conversation?.name.orEmpty(), conversation?.git?.branch, actions.back)
            if (conversation == null) {
                ShimmerBlock(Modifier.padding(16.dp), height = 120.dp)
                return@Column
            }
            val pager = rememberPagerState(initialPage = firstPage) { PAGES }
            val scope = rememberCoroutineScope()
            LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect(actions.pageShown) }
            val summary = (runs?.runs ?: subagentRuns)?.summary
            // Conversation | Queue | Subagents: the lit one is the page shown (a swipe turns it too). Queue carries how
            // many tasks wait, Subagents how many runs there are and a dot while one runs.
            val pending = tasks?.tasks?.size ?: conversation.pending
            val running = summary?.running ?: 0
            HudTabs(
                listOf(
                    stringResource(R.string.nav_chats),
                    stringResource(R.string.detail_tab_queue) + pending.takeIf { it > 0 }?.let { " $it" }.orEmpty(),
                    stringResource(R.string.runs_title) + (summary?.total ?: 0).takeIf { it > 0 }?.let { " $it" }.orEmpty(),
                ),
                selected = pager.targetPage,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                height = 48.dp,
                leading = { index, on ->
                    if (index == PAGE_SUBAGENTS && running > 0) {
                        GlowDot(if (on) CccColors.Background else CccColors.Amber, size = 6.dp)
                        Spacer(Modifier.width(5.dp))
                    }
                },
            ) { page ->
                // The lit Conversation tab opens the chat itself, as before; otherwise the tab turns the page.
                if (page == PAGE_CONVERSATION && pager.targetPage == PAGE_CONVERSATION) actions.chat()
                else scope.launch { pager.animateScrollToPage(page) }
            }
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { page ->
                when (page) {
                    PAGE_QUEUE -> QueuePage(tasks, actions.tasks)
                    PAGE_SUBAGENTS -> SubagentsPage(runs, actions.openRun)
                    else -> OverviewPage(conversation, permissions, overview, subagentRuns, actions, accounts)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** The Conversation page: the conversation's state, numbers, what waits for you and what changed. */
@Composable
private fun OverviewPage(
    conversation: Conversation,
    permissions: List<Permission>,
    overview: Overview?,
    subagentRuns: io.github.icenux.ccc.data.SubagentRuns?,
    actions: DetailActions,
    accounts: Accounts?,
) {
    val state = conversation.state
    val color = statusColor(state, conversation.needsApproval)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "hero") {
            HudPanel(accent = CccColors.LineBright, glow = true, onClick = actions.chat) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(60.dp).background(CccColors.CyanSoft, RoundedCornerShape(6.dp))
                            .border(1.dp, CccColors.LineBright, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Text(initials(conversation.name), style = MaterialTheme.typography.headlineSmall, color = CccColors.Blue, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        // In the colour of the Claude account it runs under, as in the TUI (ccc #362).
                        Text(conversation.name, style = MaterialTheme.typography.titleLarge,
                            color = conversation.accountArgb?.let(::Color) ?: CccColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(shortPath(conversation.path), style = MaterialTheme.typography.labelMedium, color = CccColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // The model it works with, and the account when it isn't the one ccc was started with.
                        listOfNotNull(conversation.model, conversation.account.ifEmpty { null }).takeIf { it.isNotEmpty() }?.let { line ->
                            Text(line.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = CccColors.Dim,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    CccChip(
                        (if (conversation.needsApproval) stringResource(R.string.needs_approval) else statusLabel(state)).uppercase(),
                        color = color, dot = true,
                    )
                }
            }
        }
        item(key = "stats") {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                val git = conversation.git
                DetailStat(tokenText(conversation.tokensToday), stringResource(R.string.dashboard_tokens), Modifier.weight(1f))
                Divider()
                DetailStat(conversation.pending.toString(), stringResource(R.string.stat_queued), Modifier.weight(1f))
                Divider()
                conversation.context?.let { context ->
                    DetailStat(context.text, stringResource(R.string.detail_context), Modifier.weight(1f), contextColor(context))
                    Divider()
                }
                subagentRuns?.takeIf { it.summary.total > 0 }?.let { runs ->
                    DetailStat(runs.summary.total.toString(), stringResource(R.string.runs_stat), Modifier.weight(1f), if (runs.summary.running > 0) CccColors.Amber else CccColors.Text)
                    Divider()
                }
                DetailStat(
                    git?.let { "+${it.added} −${it.removed}" } ?: "–",
                    stringResource(R.string.detail_changes), Modifier.weight(1f),
                )
            }
        }
        movableTo(accounts, conversation.account).takeIf { it.isNotEmpty() || conversation.switchTo != null }?.let { targets ->
            item(key = "account") { AccountPanel(conversation, targets, actions.moveToAccount) }
        }
        permissions.forEach { permission ->
            item(key = "permission:${permission.id}") {
                ApprovalCard(permission, conversation.name, onDecide = { decision, done -> actions.decide(permission, decision, done) })
            }
        }
        conversation.goal?.let { goal ->
            item(key = "goal") {
                HudPanel(accent = CccColors.Line, brackets = false, onClick = actions.goal, contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Caption(stringResource(R.string.goal))
                            Text(
                                stringResource(R.string.goal_line, goal.icon, goal.round, goal.maxRounds, if (goal.running) goal.phaseLabel else goal.statusLabel),
                                style = MaterialTheme.typography.titleSmall, color = CccColors.Text,
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = CccColors.Faint)
                    }
                }
            }
        }
        if (overview != null) overviewItems(overview)
        else conversation.git?.takeIf { it.added > 0 || it.removed > 0 || it.branch != null }?.let { git ->
            item(key = "changes") {
                HudPanel(brackets = false, accent = CccColors.Line, contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Caption(stringResource(R.string.detail_changes))
                            Text(git.branch.orEmpty(), style = MaterialTheme.typography.titleSmall, color = CccColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("+${git.added}", style = MaterialTheme.typography.labelLarge, color = CccColors.Cyan)
                        Spacer(Modifier.width(10.dp))
                        Text("−${git.removed}", style = MaterialTheme.typography.labelLarge, color = CccColors.Red)
                        val sync = listOfNotNull(git.ahead?.takeIf { it > 0 }?.let { "↑$it" }, git.behind?.takeIf { it > 0 }?.let { "↓$it" })
                        if (sync.isNotEmpty()) {
                            Spacer(Modifier.width(10.dp))
                            Text(sync.joinToString(" "), style = MaterialTheme.typography.labelLarge, color = CccColors.Dim)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.width(1.dp).fillMaxHeight(0.6f).background(CccColors.Line))
}

@Composable
private fun DetailStat(value: String, label: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color = CccColors.Text) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = CccColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The Claude accounts a conversation under [current] can move to: the other Claude Code ones (not command agents). */
internal fun movableTo(accounts: Accounts?, current: String): List<Account> =
    accounts?.accounts.orEmpty().filter { it.kind == "claude" && it.name != current }

/** "As ccc was started" for "", else the account's name. */
@Composable
private fun accountName(name: String): String = if (name.isEmpty()) stringResource(R.string.account_inherited) else name

/** The account it runs under, where it is about to move, and the choice to move it (ccc #416, A in the TUI). */
@Composable
private fun AccountPanel(conversation: Conversation, targets: List<Account>, move: (String, (Boolean) -> Unit) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    HudPanel(brackets = false, accent = CccColors.Line, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Caption(stringResource(R.string.claude_account))
                Text(accountName(conversation.account), style = MaterialTheme.typography.titleSmall,
                    color = conversation.accountArgb?.let(::Color) ?: CccColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                conversation.switchTo?.let { to ->
                    Text(stringResource(R.string.account_moving_to, accountName(to)), style = MaterialTheme.typography.labelMedium,
                        color = CccColors.Amber)
                }
            }
            if (targets.isNotEmpty() && conversation.switchTo == null) {
                androidx.compose.material3.TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.account_move)) }
            }
        }
    }
    if (choosing) {
        var sending by remember { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.account_move_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.account_move_text), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    targets.forEach { account ->
                        androidx.compose.material3.TextButton(
                            enabled = !sending,
                            onClick = { sending = true; move(account.name) { ok -> sending = false; if (ok) choosing = false } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(accountName(account.name), color = account.argb?.let(::Color) ?: CccColors.Text,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { androidx.compose.material3.TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
