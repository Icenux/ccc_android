package io.github.icenux.ccc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.ConversationStatus
import io.github.icenux.ccc.data.LimitUsage
import io.github.icenux.ccc.data.Permission
import io.github.icenux.ccc.data.Usage
import io.github.icenux.ccc.ui.theme.CccColors
import io.github.icenux.ccc.ui.theme.CccFonts
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

fun statusColor(status: ConversationStatus, needsApproval: Boolean = false): Color = when {
    needsApproval -> CccColors.Approval
    status == ConversationStatus.RUNNING -> CccColors.Running
    status == ConversationStatus.WAITING_RETRY -> CccColors.Blue
    status == ConversationStatus.PAUSED_LIMIT -> CccColors.Amber
    status == ConversationStatus.BLOCKED_ERROR -> CccColors.Red
    else -> CccColors.Dim
}

@Composable
fun statusLabel(status: ConversationStatus): String = stringResource(
    when (status) {
        ConversationStatus.IDLE -> R.string.status_idle
        ConversationStatus.RUNNING -> R.string.status_running
        ConversationStatus.WAITING_RETRY -> R.string.status_waiting_retry
        ConversationStatus.BLOCKED_ERROR -> R.string.status_blocked_error
        ConversationStatus.PAUSED_LIMIT -> R.string.status_paused_limit
        ConversationStatus.UNKNOWN -> R.string.status_unknown
    },
)

/** "14:05" today, else "21. 10. 14:05" — in the phone's time zone. */
fun shortTime(iso: String?): String? {
    iso ?: return null
    val time = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()) }
        .recoverCatching { java.time.LocalDateTime.parse(iso).atZone(ZoneId.systemDefault()) }
        .getOrNull() ?: return null
    val today = time.toLocalDate() == java.time.LocalDate.now()
    return time.format(DateTimeFormatter.ofPattern(if (today) "HH:mm" else "d. M. HH:mm"))
}

private val pretty = Json { prettyPrint = true }

fun prettyInput(input: JsonObject): String = pretty.encodeToString(JsonObject.serializer(), input)

/**
 * Claude asks to use a tool: what and with which input, Allow / Always / Deny. It pops in on a spring and folds away
 * once decided — once ccc took the decision ([onDecide]'s callback): refused, the card stays to be decided again.
 */
@Composable
fun ApprovalCard(
    permission: Permission,
    conversationName: String?,
    onDecide: (String, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var decided by androidx.compose.runtime.remember(permission.id) { androidx.compose.runtime.mutableStateOf(false) }
    var shown by androidx.compose.runtime.remember(permission.id) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(permission.id) { shown = true }
    // The decision is on its way: the buttons wait for the answer (a second tap would decide twice).
    var deciding by androidx.compose.runtime.remember(permission.id) { androidx.compose.runtime.mutableStateOf(false) }
    val decide = { decision: String ->
        if (!deciding) {
            deciding = true
            haptic.performHapticFeedback(
                if (decision == "deny") androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject
                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm,
            )
            onDecide(decision) { ok ->
                deciding = false
                decided = ok
            }
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = shown && !decided,
        enter = androidx.compose.animation.scaleIn(
            initialScale = 0.9f,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            ),
        ) + androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
        modifier = modifier,
    ) {
        HudPanel(accent = CccColors.Amber, brackets = false, glow = true, contentPadding = PaddingValues(14.dp)) {
            Text(
                stringResource(R.string.approval_title, conversationName ?: stringResource(R.string.claude), permission.tool),
                style = MaterialTheme.typography.titleSmall,
                color = CccColors.Amber,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .background(CccColors.Background, RoundedCornerShape(6.dp))
                    .border(1.dp, CccColors.Line, RoundedCornerShape(6.dp))
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    prettyInput(permission.input),
                    fontFamily = CccFonts.Mono,
                    style = MaterialTheme.typography.bodySmall,
                    color = CccColors.Cyan,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CccButton(onClick = { decide("allow") }, enabled = !deciding) { Text(stringResource(R.string.allow)) }
                CccButton(onClick = { decide("always") }, enabled = !deciding, kind = ButtonKind.SECONDARY) { Text(stringResource(R.string.always_allow)) }
                Spacer(Modifier.weight(1f))
                CccButton(onClick = { decide("deny") }, enabled = !deciding, kind = ButtonKind.GHOST, color = CccColors.Red) { Text(stringResource(R.string.deny)) }
            }
        }
    }
}

/**
 * The account's usage limits, all that Anthropic lists for it ([Usage.shown], #109): the 5-hour window and the
 * week of a Pro plan, a plan's week and a model's own one — not only the one that binds now, which left a single
 * bar. A word when usage credits carry the account past them.
 */
@Composable
fun UsageCard(usage: Usage, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        usage.shown.forEach { UsageWithReset(limitLabel(it), it.percent, it.resetsAt) }
        if (usage.credits) {
            Text(stringResource(R.string.usage_credits), style = MaterialTheme.typography.labelSmall, color = CccColors.Dim)
        }
    }
}

/** A limit by its window, a model's own one with the model ("7 days · Fable"); a kind the app has no words for as Anthropic names it. */
@Composable
internal fun limitLabel(limit: LimitUsage): String {
    val window = when {
        limit.kind == LimitUsage.SESSION -> stringResource(R.string.usage_five_hour)
        limit.kind.startsWith("weekly") -> stringResource(R.string.usage_seven_day)
        else -> limit.kind.replace('_', ' ')
    }
    return if (limit.model != null) "$window · ${limit.model}" else window
}

/** A limit's bar with, under it, when that limit resets (and how long that is from now). */
@Composable
private fun UsageWithReset(label: String, percent: Double, resetsAt: String?) {
    Column {
        UsageRow(label, percent)
        val reset = resetsAt?.let { resetLabel(it) }
        if (reset != null) {
            Text(
                stringResource(R.string.usage_resets, reset.first, reset.second),
                Modifier.padding(start = 72.dp),
                style = MaterialTheme.typography.labelSmall,
                color = CccColors.Dim,
            )
        }
    }
}

/** (clock time with weekday when not today, time left) for an ISO reset moment; null when unreadable. */
internal fun resetLabel(iso: String, now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): Pair<String, String>? {
    val time = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(now.zone) }.getOrNull() ?: return null
    val clock = time.format(DateTimeFormatter.ofPattern(if (time.toLocalDate() == now.toLocalDate()) "HH:mm" else "EEE HH:mm"))
    val minutes = java.time.Duration.between(now, time).toMinutes().coerceAtLeast(0)
    val days = minutes / (24 * 60)
    val hours = minutes % (24 * 60) / 60
    val left = when {
        days > 0 -> "$days d $hours h"
        hours > 0 -> "$hours h ${minutes % 60} min"
        else -> "$minutes min"
    }
    return clock to left
}

/**
 * For a Scaffold's bottomBar: the bar clears the gesture/navigation bar and the
 * keyboard. (A bottomBar gets no insets from the Scaffold, so with edge-to-edge
 * a text field in it sat half under the system bar.)
 */
@Composable
fun Modifier.bottomBarInsets(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))

/** Context fill colour like the limits: over 80 % amber, over 90 % red, else muted. */
internal fun contextColor(context: io.github.icenux.ccc.data.ContextFill) = when (context.level) {
    "danger" -> CccColors.Error
    "warn" -> CccColors.Amber
    else -> CccColors.Muted
}

/**
 * A label with a switch at its end, for an on/off choice; [help] is a line under the label. The label's look is the
 * caller's ([style], [color]: unspecified takes what the place around it has).
 */
@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    help: String? = null,
    enabled: Boolean = true,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current,
    color: Color = CccColors.Text,
    onChange: (Boolean) -> Unit,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = if (help != null) 12.dp else 0.dp)) {
            Text(label, style = style, color = if (enabled) color else CccColors.Faint)
            if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** "2025-10-21 14:05": an ISO time of ccc's to the minute, as it stands (no time zone is applied); "" for none. */
internal fun minuteStamp(iso: String?): String = iso?.take(16)?.replace('T', ' ').orEmpty()

/** "Delete this conversation?", asked before it is deleted (from the list and from the chat). */
@Composable
internal fun DeleteConversationDialog(name: String, onClose: () -> Unit, onDelete: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(stringResource(R.string.delete_text, name)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onClose(); onDelete() }) {
                Text(stringResource(R.string.delete), color = CccColors.Error)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The approvals waiting, each with the conversation it belongs to under it (a tap opens that one): the Approvals screen and the bell's window. */
internal fun androidx.compose.foundation.lazy.LazyListScope.approvalItems(
    permissions: List<Permission>,
    onDecide: (Permission, String, (Boolean) -> Unit) -> Unit,
    onOpen: (Int) -> Unit,
) {
    items(permissions.size, key = { permissions[it].id }) { index ->
        val permission = permissions[index]
        Column {
            ApprovalCard(permission, permission.conversation, onDecide = { decision, done -> onDecide(permission, decision, done) })
            androidx.compose.material3.TextButton(onClick = { onOpen(permission.conversationId) }) {
                Text(permission.conversation ?: "#${permission.conversationId}")
            }
        }
    }
}

/**
 * The text of a field that the view model keeps too (the search, the list's filter). The field shows what was typed
 * at once: shown from the model's flow, it came back a moment later, and fast typing lost letters and moved the
 * cursor. The model's value is taken only when it is no echo of what was typed here (the model was reset).
 */
internal class TypedText(initial: String) {
    var text by androidx.compose.runtime.mutableStateOf(initial)
        private set

    /** What was typed and has not come back from the model yet. */
    private val sent = ArrayDeque<String>()
    private var seen = initial

    fun type(value: String) {
        text = value
        sent.addLast(value)
        if (sent.size > 64) sent.removeFirst()
    }

    /** The model's value now. */
    fun model(value: String) {
        if (value == seen) return
        seen = value
        val echo = sent.indexOf(value)
        if (echo >= 0) repeat(echo + 1) { sent.removeFirst() }  // ours, with everything typed before it
        else { sent.clear(); text = value }
    }
}

@Composable
internal fun rememberTyped(model: String): TypedText =
    androidx.compose.runtime.remember { TypedText(model) }.also { it.model(model) }
