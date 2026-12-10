package io.github.icenux.ccc.ui


import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Conversation
import io.github.icenux.ccc.data.Task
import io.github.icenux.ccc.data.Tasks
import io.github.icenux.ccc.ui.theme.CccColors

/** What the task queue page can do. */
class TasksActions(
    /** A new task (text, when); the callback says whether ccc took it — the dialog closes only then. */
    val add: (String, String, (Boolean) -> Unit) -> Unit,
    val edit: (Int, String, String, (Boolean) -> Unit) -> Unit,
    val remove: (Int) -> Unit,
    val move: (Int, Int) -> Unit,
    val paused: (Boolean) -> Unit,
    val autoContinue: (Boolean) -> Unit,
    /** May ccc move it to another account at a usage limit: true / false, null = as the settings say (ccc #416). */
    val switchAccount: (Boolean?) -> Unit = {},
)

/**
 * The conversation's task queue (t in ccc): add, edit, reorder, remove; pause it, auto-continue.
 * A page of the conversation's overview next to its numbers (#83), not a screen of its own.
 */
@Composable
fun QueuePage(queue: Tasks?, actions: TasksActions, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf<Task?>(null) }
    var adding by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (queue == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            item {
                Column {
                    SwitchRow(stringResource(R.string.task_paused), queue.paused, Modifier.padding(vertical = 4.dp), onChange = actions.paused)
                    SwitchRow(stringResource(R.string.auto_continue), queue.autoContinue, Modifier.padding(vertical = 4.dp), onChange = actions.autoContinue)
                    SwitchAccountRow(queue.switchAccount, actions.switchAccount)
                }
            }
            if (queue.tasks.isEmpty()) {
                item { Text(stringResource(R.string.tasks_empty), color = CccColors.Muted, modifier = Modifier.padding(16.dp)) }
            }
            itemsIndexed(queue.tasks, key = { _, task -> task.id }) { position, task ->
                TaskCard(position, task, last = position == queue.tasks.lastIndex, actions, Modifier.animateItem()) { editing = task }
            }
        }
        FloatingActionButton(
            onClick = { adding = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = CccColors.Claude,
            contentColor = Color.Black,
        ) {
            Icon(Icons.Filled.Add, stringResource(R.string.task_add))
        }
    }
    editing?.let { task ->
        TaskDialog(task, onClose = { editing = null }) { _, text, whenText, done -> actions.edit(task.id, text, whenText, done) }
    }
    if (adding) {
        TaskDialog(null, onClose = { adding = false }) { _, text, whenText, done -> actions.add(text, whenText, done) }
    }
}

@Composable
private fun TaskCard(position: Int, task: Task, last: Boolean, actions: TasksActions, modifier: Modifier, onEdit: () -> Unit) {
    Card(
        modifier.fillMaxWidth().clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = CccColors.Surface),
        border = BorderStroke(1.dp, CccColors.Line),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${position + 1}.", color = CccColors.Title, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
            Column(Modifier.weight(1f)) {
                Text(task.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val notes = listOfNotNull(
                    shortTime(task.notBefore)?.let { stringResource(R.string.task_at, it) },
                    stringResource(R.string.task_by_routine).takeIf { task.byRoutine },
                )
                if (notes.isNotEmpty()) {
                    Text(notes.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = CccColors.Waiting)
                }
            }
            Column {
                IconButton(onClick = { actions.move(task.id, -1) }, enabled = position > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up))
                }
                IconButton(onClick = { actions.move(task.id, 1) }, enabled = !last) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down))
                }
            }
            Column {
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, stringResource(R.string.edit)) }
                IconButton(onClick = { actions.remove(task.id) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.delete), tint = CccColors.Error)
                }
            }
        }
    }
}

/**
 * A task's text and when it may start (empty: as soon as possible; HH:MM, YYYY-MM-DD HH:MM, reset): [task] to edit,
 * or a new one — from the Tasks tab with [conversations] to choose whose queue it goes to (null: the queue is known).
 * [onSave] gets that conversation's id (-1: none to choose). It closes once ccc took it: refused (a time it cannot
 * read, say), it stays open with what was typed.
 */
@Composable
internal fun TaskDialog(
    task: Task?,
    onClose: () -> Unit,
    conversations: List<Conversation>? = null,
    onSave: (Int, String, String, (Boolean) -> Unit) -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    var id by rememberSaveable { mutableIntStateOf(conversations?.firstOrNull()?.id ?: -1) }
    var text by rememberSaveable(task?.id) { mutableStateOf(task?.text.orEmpty()) }
    var whenText by rememberSaveable(task?.id) { mutableStateOf(minuteStamp(task?.notBefore)) }
    // With the conversation to choose above it, the text has a little less room.
    val lines = if (conversations == null) 4 to 10 else 3 to 8
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (task == null) R.string.task_add else R.string.task_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (conversations != null) {
                    Picker(
                        stringResource(R.string.queue_for_conversation), id.toString(),
                        conversations.map { it.id.toString() to it.name },
                    ) { id = it.toInt() }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, minLines = lines.first, keyboardOptions = SentenceKeyboard,
                    maxLines = lines.second, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = whenText,
                    onValueChange = { whenText = it },
                    label = { Text(stringResource(R.string.task_when)) },
                    placeholder = { Text(stringResource(R.string.task_when_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    saving = true
                    onSave(id, text.trim(), whenText.trim()) { ok -> saving = false; if (ok) onClose() }
                },
                enabled = text.isNotBlank() && (conversations == null || id >= 0) && !saving,
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** At a usage limit, move to another account: as the settings say / yes / no (ccc #416, as in the TUI's task editor). */
@Composable
private fun SwitchAccountRow(value: Boolean?, onChange: (Boolean?) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(stringResource(R.string.switch_account_at_limit), color = CccColors.Text)
        val choices = listOf(null to R.string.switch_account_as_settings, true to R.string.switch_account_yes, false to R.string.switch_account_no)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            choices.forEachIndexed { index, (choice, label) ->
                SegmentedButton(
                    selected = value == choice,
                    onClick = { if (value != choice) onChange(choice) },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    icon = {},  // no tick: three labels side by side need the room
                ) { Text(stringResource(label), maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        Text(stringResource(R.string.switch_account_default_hint), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted,
            modifier = Modifier.padding(top = 4.dp))
    }
}
