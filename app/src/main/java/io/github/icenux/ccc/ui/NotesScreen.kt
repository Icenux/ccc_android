package io.github.icenux.ccc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Note
import io.github.icenux.ccc.ui.theme.CccColors

/** What the notes screen can do. */
class NotesActions(
    val back: () -> Unit,
    /** Filter the list: the path or the text has it ("" = all). */
    val search: (String) -> Unit,
    /** Open one note (the list has no text). */
    val open: (String) -> Unit,
    /** Start a note under this name (nothing exists on the computer until it is saved). */
    val create: (String) -> Unit,
    /** Leave the editor (it asks first when there is unsaved text). */
    val close: () -> Unit,
    /** Save a note with this text; the callback says whether it worked (the editor stays open when it did not). */
    val save: (Note, String, (Boolean) -> Unit) -> Unit,
    val rename: (Note, String) -> Unit,
    val delete: (Note) -> Unit,
    /** Into the notes' archive (true) or back into the list (false). */
    val archive: (Note, Boolean) -> Unit = { _, _ -> },
    /** The archive's conversations half (#129). */
    val archiveConversations: () -> Unit = {},
)

/** A note's name as the list shows it: its path without ".md" — never the start of its text. */
internal fun noteName(note: Note): String = note.path.removeSuffix(".md")

/**
 * ccc's own notes (N in ccc): Markdown files in ccc's folder on the computer, shared with it, so what is written here
 * is in ccc's list a moment later and the other way round. The list on top, a note opens in an editor with a preview.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotesScreen(state: NotesState, snackbar: SnackbarHostState, actions: NotesActions) {
    val open = state.open
    if (open != null) {
        NoteEditor(open, state.archived, snackbar, actions)
        return
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf(state.query) }
    // The note held down: its menu (archive / restore, delete), and the one to confirm deleting.
    var held by remember { mutableStateOf<Note?>(null) }
    var deleting by remember { mutableStateOf<Note?>(null) }
    Scaffold(
        topBar = {
            androidx.compose.foundation.layout.Column {
                // The notes' archive is one half of the archive (#129): its title is the archive's, the switch goes to the conversations.
                HudHeader(stringResource(if (state.archived) R.string.archive else R.string.notes), null, actions.back)
                if (state.archived) ArchiveSwitch(notes = true, onSwitch = { if (!it) actions.archiveConversations() })
            }
        },
        floatingActionButton = {
            if (!state.archived) {
                FloatingActionButton(onClick = { creating = true }, containerColor = CccColors.Waiting, contentColor = Color.Black) {
                    Icon(Icons.Filled.Add, stringResource(R.string.note_add))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(stringResource(if (state.archived) R.string.notes_archive_hint else R.string.notes_hint),
                    style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
            }
            item {
                OutlinedTextField(query, { query = it; actions.search(it) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.notes_search)) })
            }
            val notes = state.notes
            if (notes == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            if (notes.isEmpty()) {
                item {
                    Text(stringResource(when {
                        query.isNotBlank() -> R.string.notes_no_match
                        state.archived -> R.string.notes_archive_empty
                        else -> R.string.notes_empty
                    }),
                        color = CccColors.Muted, modifier = Modifier.padding(8.dp))
                }
            }
            items(notes, key = { it.path }) { note ->
                Box {
                    Card(
                        Modifier.fillMaxWidth().clip(CardDefaults.shape)
                            .combinedClickable(onClick = { actions.open(note.path) }, onLongClick = { held = note }),
                        colors = CardDefaults.cardColors(containerColor = CccColors.Surface),
                        border = BorderStroke(1.dp, CccColors.Line),
                    ) {
                        // The note's name only (not the start of its text), and when it changed.
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(noteName(note), color = CccColors.Title, fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(minuteStamp(note.modified), style = MaterialTheme.typography.labelMedium,
                                color = CccColors.Muted, maxLines = 1)
                        }
                    }
                    DropdownMenu(expanded = held?.path == note.path, onDismissRequest = { held = null }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (state.archived) R.string.note_restore else R.string.note_archive)) },
                            onClick = { held = null; actions.archive(note, !state.archived) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete), color = CccColors.Error) },
                            onClick = { held = null; deleting = note },
                        )
                    }
                }
            }
        }
    }
    deleting?.let { note ->
        DeleteNoteDialog(note, onDismiss = { deleting = null }) { deleting = null; actions.delete(note) }
    }
    if (creating) {
        NoteNameDialog(
            title = stringResource(R.string.note_add),
            initial = "",
            onDismiss = { creating = false },
            onDone = { creating = false; actions.create(it) },
        )
    }
}

/** A name for a note: folders with / (ideas/api), the .md is added. */
@Composable
private fun NoteNameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.note_name)) }, supportingText = { Text(stringResource(R.string.note_name_hint)) })
        },
        confirmButton = { TextButton(onClick = { onDone(name) }, enabled = Note.pathOf(name).isNotEmpty()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DeleteNoteDialog(note: Note, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_delete_title)) },
        text = { Text(stringResource(R.string.note_delete_text, note.path)) },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = CccColors.Error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * One note: opened, it shows the rendered preview (a new one opens for writing); edit, save, rename, archive, delete.
 * An archived note is only read: restore or delete it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteEditor(note: Note, archived: Boolean, snackbar: SnackbarHostState, actions: NotesActions) {
    // A note not saved yet is not told apart by its path: naming it again must not start its text anew.
    val identity = if (note.isNew) "" else note.path
    var text by rememberSaveable(identity, note.version) { mutableStateOf(note.content) }
    var preview by rememberSaveable(identity) { mutableStateOf(!note.isNew || archived) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val dirty = text != note.content
    val canSave = dirty && !saving && (text.isNotBlank() || !note.isNew)
    val save: (then: () -> Unit) -> Unit = { then ->
        saving = true
        actions.save(note, text) { ok -> saving = false; if (ok) then() }
    }
    // Where to after "save or discard?": null is the list of notes (Back), else where the bottom bar or the menu led.
    var leavingTo by remember { mutableStateOf<(() -> Unit)?>(null) }
    val leave = { leavingTo = null; if (dirty) discarding = true else actions.close() }
    BackHandler(onBack = leave)
    // The bottom bar and the menu stay (as on the list of notes), but with unsaved text they ask first, as Back does.
    val guard = LocalLeaveGuard.current
    val unsaved by rememberUpdatedState(dirty)
    DisposableEffect(guard) {
        val ask: (() -> Unit) -> Unit = { proceed -> if (unsaved) { leavingTo = proceed; discarding = true } else proceed() }
        guard?.ask = ask
        onDispose { if (guard?.ask === ask) guard.ask = null }
    }
    Scaffold(
        topBar = { HudHeader(noteName(note), null, leave) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // imePadding: the text being written stays above the keyboard; the field or the preview scrolls inside.
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (archived) {
                    TextButton(onClick = { actions.archive(note, false) }) { Text(stringResource(R.string.note_restore)) }
                } else {
                    TextButton(onClick = { preview = !preview }) {
                        Text(stringResource(if (preview) R.string.note_edit else R.string.note_preview))
                    }
                    TextButton(onClick = { save {} }, enabled = canSave) { Text(stringResource(R.string.save)) }
                    // Also with unsaved text: it is saved first, then renamed (a new note is only named again).
                    TextButton(onClick = { renaming = true }, enabled = !saving) { Text(stringResource(R.string.note_rename)) }
                    TextButton(onClick = { actions.archive(note, true) }, enabled = !note.isNew && !dirty) {
                        Text(stringResource(R.string.note_archive))
                    }
                }
                TextButton(onClick = { deleting = true }, enabled = !note.isNew) { Text(stringResource(R.string.delete), color = CccColors.Error) }
            }
            if (preview) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    MarkdownText(text, document = true)
                    Spacer(Modifier.height(24.dp))
                }
            } else {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f).fillMaxWidth(), keyboardOptions = SentenceKeyboard,
                    label = { Text(stringResource(R.string.note_text)) })
            }
        }
    }
    if (renaming) {
        NoteNameDialog(stringResource(R.string.note_rename), noteName(note), { renaming = false }) { name ->
            renaming = false
            if (dirty && !note.isNew) save { actions.rename(note, name) } else actions.rename(note, name)
        }
    }
    if (deleting) {
        DeleteNoteDialog(note, onDismiss = { deleting = false }) { deleting = false; actions.delete(note) }
    }
    if (discarding) {
        // Leaving with unsaved text: save it, leave without it, or stay.
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.note_discard_title)) },
            text = { Text(stringResource(R.string.note_discard_text)) },
            confirmButton = {
                TextButton(onClick = { discarding = false; save { (leavingTo ?: actions.close)() } }, enabled = canSave) {
                    Text(stringResource(R.string.note_save_and_leave))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { discarding = false; (leavingTo ?: actions.close)() }) { Text(stringResource(R.string.note_discard), color = CccColors.Error) }
                    TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}
