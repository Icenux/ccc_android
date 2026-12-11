package io.github.icenux.ccc.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Permission
import io.github.icenux.ccc.ui.theme.CccColors

/**
 * A window that floats at the top over the screen (the search, the bell's approvals — #85): the screen and its
 * bottom bar stay where they are; a tap beside it or Back closes it.
 */
@Composable
fun TopPopup(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FloatingWindow(onDismiss, Alignment.TopCenter, enter = slideInVertically { -it / 3 } + fadeIn()) { inside ->
            HudPanel(
                Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.7f).dp)
                    .then(inside),
                accent = CccColors.Cyan,
                brackets = false,
                contentPadding = PaddingValues(12.dp),
                content = content,
            )
        }
    }
}

/**
 * What the app's floating windows share (the menu, the search and the bell, the quick look at the tokens): over the
 * whole screen, darkened by [scrim], the panel comes in by [enter] at [alignment] ([place] is its room there). A tap
 * beside the panel is [onDismiss]; [panel] is handed the modifier that keeps a tap inside it from being one.
 */
@Composable
internal fun FloatingWindow(
    onDismiss: () -> Unit,
    alignment: Alignment,
    place: Modifier = Modifier,
    scrim: Color = Color.Transparent,
    enter: EnterTransition,
    panel: @Composable (inside: Modifier) -> Unit,
) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val none = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().background(scrim).clickable(none, indication = null, onClick = onDismiss)) {
        AnimatedVisibility(shown, Modifier.align(alignment).then(place), enter = enter) {
            panel(Modifier.clickable(none, indication = null) {})
        }
    }
}

/** The search over every conversation, as a window at the top instead of a screen of its own (#85). */
@Composable
fun SearchPopup(state: SearchState, onSearch: (String) -> Unit, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    val typed = rememberTyped(state.query)
    TopPopup(onDismiss) {
        OutlinedTextField(
            value = typed.text,
            onValueChange = { typed.type(it); onSearch(it) },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = CccColors.Cyan) },
            trailingIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.close)) } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        SearchResults(state, onOpen)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * The bell's window (#130): everything that waits for you now. An approval is decided right here; anything else
 * leads where it is dealt with — its conversation, the limits, the update — and is gone once it is.
 */
@Composable
fun NotificationsPopup(
    items: List<io.github.icenux.ccc.data.BellItem>,
    onDecide: (Permission, String, (Boolean) -> Unit) -> Unit,
    onOpen: (Int) -> Unit,
    onLimits: (() -> Unit)?,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    TopPopup(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bell), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = CccColors.Text)
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.close), tint = CccColors.Dim) }
        }
        if (items.isEmpty()) {
            Text(stringResource(R.string.bell_empty), color = CccColors.Muted, modifier = Modifier.padding(vertical = 12.dp))
        }
        val approvals = items.filterIsInstance<io.github.icenux.ccc.data.BellItem.Approval>().map { it.permission }
        val others = items.filterNot { it is io.github.icenux.ccc.data.BellItem.Approval }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            approvalItems(approvals, onDecide, onOpen)
            items(others.size, key = { others[it].key }) { index ->
                when (val item = others[index]) {
                    is io.github.icenux.ccc.data.BellItem.Question -> BellRow(CccColors.Red, item.question.name,
                        stringResource(R.string.prompt_title) + ": " + item.question.prompt.question.ifBlank { item.question.prompt.options.firstOrNull()?.label.orEmpty() }) {
                        onOpen(item.question.conversationId)
                    }
                    is io.github.icenux.ccc.data.BellItem.NeedsYou -> {
                        val w = item.waiting
                        val (color, text) = when (w.kind) {
                            "error" -> CccColors.Red to stringResource(R.string.waiting_error)
                            "limit" -> CccColors.Amber to stringResource(R.string.waiting_limit)
                            "done" -> CccColors.Claude to stringResource(R.string.waiting_done)
                            else -> CccColors.Cyan to w.label
                        }
                        BellRow(color, w.name, text) { onOpen(w.conversationId) }
                    }
                    is io.github.icenux.ccc.data.BellItem.Limit -> BellRow(CccColors.Amber, stringResource(R.string.usage_limit_title),
                        io.github.icenux.ccc.notify.WatchService.usageLimitText(context, item.limit), onLimits)
                    is io.github.icenux.ccc.data.BellItem.Update -> BellRow(CccColors.Cyan, stringResource(R.string.update_notification_title),
                        item.version?.let { stringResource(R.string.update_available, it) } ?: stringResource(R.string.update_available_any), onUpdate)
                    is io.github.icenux.ccc.data.BellItem.Approval -> Unit
                }
            }
        }
    }
}

/** One line of the bell: a coloured mark, what it is about, what happened; a tap leads there ([onClick] null: nowhere). */
@Composable
private fun BellRow(color: androidx.compose.ui.graphics.Color, title: String, text: String, onClick: (() -> Unit)?) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth().then(Modifier.clip(shape)).background(CccColors.Surface, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlowDot(color)
        androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 10.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = CccColors.Text, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (onClick != null) Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = CccColors.Faint)
    }
}

