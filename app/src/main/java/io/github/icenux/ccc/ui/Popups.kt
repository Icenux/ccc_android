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

/** The bell: the approvals waiting, decided right here, in a window at the top (#85). */
@Composable
fun ApprovalsPopup(
    permissions: List<Permission>,
    onDecide: (Permission, String, (Boolean) -> Unit) -> Unit,
    onOpen: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    TopPopup(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.approvals), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = CccColors.Text)
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.close), tint = CccColors.Dim) }
        }
        if (permissions.isEmpty()) {
            Text(stringResource(R.string.no_approvals), color = CccColors.Muted, modifier = Modifier.padding(vertical = 12.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            approvalItems(permissions, onDecide, onOpen)
        }
    }
}
