package io.github.icenux.ccc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.ui.theme.CccColors

/** The archive's two halves, conversations and notes, one tap apart (#129). */
@Composable
fun ArchiveSwitch(notes: Boolean, onSwitch: (notes: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(shape).border(1.dp, CccColors.Line, shape)
            .background(CccColors.Surface, shape).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(false to R.string.conversations, true to R.string.notes).forEach { (forNotes, label) ->
            val on = forNotes == notes
            val inner = RoundedCornerShape(4.dp)
            Box(
                Modifier.weight(1f).clip(inner).background(if (on) CccColors.CyanSoft else CccColors.Surface, inner)
                    .semantics { selected = on }
                    .clickable(enabled = !on, role = Role.Tab) { onSwitch(forNotes) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = if (on) CccColors.Cyan else CccColors.Dim)
            }
        }
    }
}
