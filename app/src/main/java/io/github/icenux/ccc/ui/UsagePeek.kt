package io.github.icenux.ccc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.ConversationDetail
import io.github.icenux.ccc.ui.theme.CccColors

/**
 * A quick look at a conversation's tokens, floating under its top bar: how full its context is, what it used today
 * and the limits of the account it runs under — as Anthropic reports them for that account, never another's.
 */
@Composable
internal fun UsagePeekWindow(
    detail: ConversationDetail,
    peek: UsagePeek,
    onConnect: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val none = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(none, indication = null, onClick = onClose),
    ) {
        androidx.compose.animation.AnimatedVisibility(
            shown,
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                // Under the top bar, at the end of its buttons.
                .padding(start = 16.dp, end = 16.dp, top = 64.dp),
            enter = fadeIn() + scaleIn(initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            HudPanel(
                Modifier.widthIn(max = 340.dp).fillMaxWidth().clickable(none, indication = null) {},
                accent = CccColors.Cyan,
                brackets = false,
                contentPadding = PaddingValues(16.dp),
            ) {
                PeekContent(detail, peek, onConnect)
            }
        }
    }
}

@Composable
private fun PeekContent(detail: ConversationDetail, peek: UsagePeek, onConnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caption(stringResource(R.string.usage_peek_title), Modifier.weight(1f))
            detail.account?.let { account ->
                val plan = peek.usage?.plan?.takeIf { it.isNotEmpty() }
                Text(
                    (account.ifEmpty { stringResource(R.string.account_inherited) }) + plan?.let { " · $it" }.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = detail.accountArgb?.let { Color(it) } ?: CccColors.Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // The context: as Claude Code's status line reported it to ccc.
        val context = detail.context
        if (context != null) {
            Column {
                UsageRow(stringResource(R.string.usage_context), context.percent)
                context.sizes.takeIf { it.isNotEmpty() }?.let {
                    Text(it, Modifier.padding(start = 72.dp), style = MaterialTheme.typography.labelSmall, color = CccColors.Dim)
                }
            }
        } else {
            Text(stringResource(R.string.usage_context_unknown), style = MaterialTheme.typography.bodySmall, color = CccColors.Dim)
            if (peek.statusline == false && detail.account != null) {
                Text(stringResource(R.string.usage_statusline_hint), style = MaterialTheme.typography.labelSmall, color = CccColors.Faint)
                CccButton(onClick = onConnect, enabled = !peek.connecting, kind = ButtonKind.GHOST) {
                    Text(stringResource(R.string.usage_statusline_connect))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.usage_today), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = CccColors.Dim)
            Text(tokenText(detail.tokensToday), style = MaterialTheme.typography.labelMedium, color = CccColors.Text)
        }
        Spacer(Modifier.height(2.dp))
        Caption(stringResource(R.string.usage_limits))
        when {
            peek.loading -> ShimmerBlock(height = 48.dp)
            peek.usage == null -> Text(stringResource(R.string.usage_unknown), style = MaterialTheme.typography.bodySmall, color = CccColors.Dim)
            else -> UsageCard(peek.usage)
        }
    }
}
