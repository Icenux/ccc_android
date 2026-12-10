package io.github.icenux.ccc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Pipeline
import io.github.icenux.ccc.data.PipelineNode
import io.github.icenux.ccc.data.PipelineRun
import io.github.icenux.ccc.ui.theme.CccColors
import io.github.icenux.ccc.ui.theme.CccFonts

// ccc's workflows (Icenux/ccc_TUI#435): the list, one workflow with its runs, one run with its steps. The app
// follows them, starts one, answers an approval step and stops a run; changing a workflow stays on the computer.

/** What the workflow screens can do. */
class PipelinesActions(
    val back: () -> Unit,
    val open: (String) -> Unit = {},
    val openRun: (Int) -> Unit = {},
    /** Start it with these inputs; the callback gets the new run (null: ccc refused, the form stays open). */
    val run: (String, Map<String, String>, (Int?) -> Unit) -> Unit = { _, _, _ -> },
    val stop: (Int) -> Unit = {},
    /** Approve (true) or reject the step the run waits at, with a note; the callback hears whether ccc took it. */
    val answer: (Int, Boolean, String, (Boolean) -> Unit) -> Unit = { _, _, _, _ -> },
)

/** A run's or a step's state as a colour: working, waiting for you, gone wrong, done. */
internal fun statusColor(status: String): Color = when (status) {
    "running", "queued", "stopping" -> CccColors.Running
    "waiting" -> CccColors.Waiting
    "failed", "error", "rejected" -> CccColors.Error
    "succeeded", "done", "approved", "reused" -> CccColors.Claude
    else -> CccColors.Muted
}

@Composable
fun PipelinesScreen(state: PipelinesState, snackbar: SnackbarHostState, actions: PipelinesActions) {
    Scaffold(
        topBar = { HudHeader(stringResource(R.string.pipelines), null, actions.back) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val list = state.list
            if (list == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            if (list.isEmpty()) {
                item { Text(stringResource(R.string.pipelines_empty), color = CccColors.Muted, modifier = Modifier.padding(8.dp)) }
            }
            items(list, key = { it.name }) { pipeline ->
                Column(Modifier.clickable { actions.open(pipeline.name) }) {
                    Section(pipeline.title.ifEmpty { pipeline.name }) { PipelineSummary(pipeline) }
                }
            }
        }
    }
}

@Composable
private fun PipelineSummary(pipeline: Pipeline) {
    if (pipeline.steps.isNotEmpty()) {
        Text(pipeline.steps, style = MaterialTheme.typography.bodySmall, color = CccColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val next = shortTime(pipeline.nextRunAt)?.takeIf { pipeline.enabled }
    Text(
        listOfNotNull(
            pipeline.triggers.joinToString(", ").ifEmpty { null },
            next?.let { stringResource(R.string.routine_next, it) },
            stringResource(R.string.pipeline_off).takeIf { !pipeline.enabled },
        ).joinToString(" · "),
        style = MaterialTheme.typography.labelMedium, color = CccColors.Faint,
    )
    pipeline.lastRun?.let { RunLine(it) }
}

/** "#12 · running · waits for you at ask · 10.12. 09:30" */
@Composable
private fun RunLine(run: PipelineRun, modifier: Modifier = Modifier) {
    val color = if (run.waitingNode != null) CccColors.Waiting else statusColor(run.status)
    Text(
        listOfNotNull(
            "#${run.id}",
            run.statusLabel.ifEmpty { run.status },
            run.waitingNode?.let { stringResource(R.string.pipeline_waits_at, it) },
            shortTime(run.startedAt ?: run.createdAt),
        ).joinToString(" · "),
        style = MaterialTheme.typography.labelMedium, color = color, fontFamily = CccFonts.Mono, modifier = modifier,
    )
}

@Composable
fun PipelineScreen(state: PipelinesState, name: String, snackbar: SnackbarHostState, actions: PipelinesActions) {
    val pipeline = state.list?.find { it.name == name }
    var starting by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { HudHeader(pipeline?.title?.ifEmpty { null } ?: name, name.takeIf { pipeline?.title?.isNotEmpty() == true }, actions.back) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pipeline == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            item {
                Section(stringResource(R.string.pipeline_about)) {
                    if (pipeline.description.isNotEmpty()) Text(pipeline.description, style = MaterialTheme.typography.bodyMedium)
                    PipelineSummary(pipeline.copy(lastRun = null))
                    if (pipeline.canRun) {
                        Button(onClick = { starting = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.pipeline_run))
                        }
                    } else {
                        Text(stringResource(R.string.pipeline_run_off), style = MaterialTheme.typography.bodySmall, color = CccColors.Muted)
                    }
                }
            }
            item { Caption(stringResource(R.string.pipeline_runs), Modifier.padding(start = 4.dp, top = 6.dp)) }
            val runs = state.runs.takeIf { state.name == name }
            when {
                runs == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                runs.isEmpty() -> item { Text(stringResource(R.string.pipeline_no_runs), color = CccColors.Muted, modifier = Modifier.padding(8.dp)) }
                else -> items(runs, key = { it.id }) { run ->
                    Column(Modifier.fillMaxWidth().clickable { actions.openRun(run.id) }.padding(horizontal = 4.dp, vertical = 6.dp)) {
                        RunLine(run)
                        Text(listOfNotNull(run.trigger.ifEmpty { null }, run.error.ifEmpty { null }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = if (run.error.isEmpty()) CccColors.Faint else CccColors.Error,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (starting && pipeline != null) {
        RunDialog(pipeline, onClose = { starting = false }) { inputs, done ->
            actions.run(pipeline.name, inputs) { id ->
                done()
                if (id != null) { starting = false; actions.openRun(id) }
            }
        }
    }
}

/** The inputs to start it with, prefilled with their defaults. */
@Composable
private fun RunDialog(pipeline: Pipeline, onClose: () -> Unit, onRun: (Map<String, String>, () -> Unit) -> Unit) {
    val values = remember { mutableStateMapOf<String, String>().apply { pipeline.inputs.forEach { put(it.name, it.default) } } }
    var sending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pipeline_run_title, pipeline.title.ifEmpty { pipeline.name })) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pipeline.inputs.isEmpty()) Text(stringResource(R.string.pipeline_run_no_inputs))
                pipeline.inputs.forEach { input ->
                    OutlinedTextField(
                        value = values[input.name].orEmpty(),
                        onValueChange = { values[input.name] = it },
                        label = { Text(input.name) },
                        supportingText = input.description.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !sending, onClick = { sending = true; onRun(values.toMap()) { sending = false } }) {
                Text(stringResource(R.string.pipeline_run))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PipelineRunScreen(state: PipelinesState, id: Int, snackbar: SnackbarHostState, actions: PipelinesActions) {
    val run = state.run?.takeIf { it.id == id }
    var answering by remember { mutableStateOf<Boolean?>(null) }
    var stopping by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            HudHeader(stringResource(R.string.pipeline_run_number, id), run?.let { it.title.ifEmpty { it.pipeline } }, actions.back)
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (run == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            item {
                Section(stringResource(R.string.pipeline_run_state)) {
                    RunLine(run)
                    if (run.trigger.isNotEmpty()) Text(run.trigger, style = MaterialTheme.typography.bodySmall, color = CccColors.Faint)
                    run.input.takeIf { it.isNotEmpty() }?.let { input ->
                        Text(input.entries.joinToString("\n") { "${it.key} = ${it.value}" },
                            style = MaterialTheme.typography.bodySmall, fontFamily = CccFonts.Mono, color = CccColors.Muted)
                    }
                    if (run.error.isNotEmpty()) Text(run.error, style = MaterialTheme.typography.bodySmall, color = CccColors.Error)
                    if (!run.finished) {
                        OutlinedButton(onClick = { stopping = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.pipeline_stop), color = CccColors.Error)
                        }
                    }
                }
            }
            run.waitingNode?.let { node ->
                item {
                    Section(stringResource(R.string.pipeline_waits_for_you)) {
                        Text(stringResource(R.string.pipeline_waits_text, run.nodes.find { it.id == node }?.title?.ifEmpty { null } ?: node),
                            style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { answering = true }, modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = CccColors.Claude, contentColor = Color.Black)) {
                                Text(stringResource(R.string.approve))
                            }
                            OutlinedButton(onClick = { answering = false }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.reject), color = CccColors.Error)
                            }
                        }
                    }
                }
            }
            item { Caption(stringResource(R.string.pipeline_steps), Modifier.padding(start = 4.dp, top = 6.dp)) }
            items(run.nodes, key = { it.id }) { NodeCard(it) }
        }
    }
    answering?.let { approve ->
        AnswerDialog(approve, onClose = { answering = null }) { note, done ->
            actions.answer(id, approve, note) { ok -> done(); if (ok) answering = null }
        }
    }
    if (stopping) {
        AlertDialog(
            onDismissRequest = { stopping = false },
            title = { Text(stringResource(R.string.pipeline_stop_title)) },
            text = { Text(stringResource(R.string.pipeline_stop_text)) },
            confirmButton = {
                TextButton(onClick = { stopping = false; actions.stop(id) }) { Text(stringResource(R.string.pipeline_stop), color = CccColors.Error) }
            },
            dismissButton = { TextButton(onClick = { stopping = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NodeCard(node: PipelineNode) {
    var open by rememberSaveable(node.id) { mutableStateOf(false) }
    val more = node.output.isNotEmpty() || node.input.isNotEmpty()
    Section(node.title.ifEmpty { node.id }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(node.typeLabel.ifEmpty { node.type }, stringResource(R.string.pipeline_attempt, node.attempt).takeIf { node.attempt > 1 })
                .joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = CccColors.Faint)
            Spacer(Modifier.weight(1f))
            Text(node.statusLabel.ifEmpty { node.status }, style = MaterialTheme.typography.labelMedium, color = statusColor(node.status),
                fontFamily = CccFonts.Mono)
        }
        if (node.error.isNotEmpty()) Text(node.error, style = MaterialTheme.typography.bodySmall, color = CccColors.Error)
        if (more) {
            val shown = if (open) node.output.ifEmpty { node.input } else node.output.ifEmpty { node.input }.lines().take(4).joinToString("\n")
            Text(shown, style = MaterialTheme.typography.bodySmall, fontFamily = CccFonts.Mono, color = CccColors.Muted,
                modifier = Modifier.fillMaxWidth().clickable { open = !open })
            if (!open && shown != node.output.ifEmpty { node.input }) {
                Text(stringResource(R.string.pipeline_show_all), style = MaterialTheme.typography.labelMedium, color = CccColors.Cyan,
                    modifier = Modifier.clickable { open = true })
            }
        }
    }
}

@Composable
private fun AnswerDialog(approve: Boolean, onClose: () -> Unit, onSend: (String, () -> Unit) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (approve) R.string.pipeline_approve_title else R.string.pipeline_reject_title)) },
        text = {
            OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.pipeline_note)) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(enabled = !sending, onClick = { sending = true; onSend(note.trim()) { sending = false } }) {
                Text(stringResource(if (approve) R.string.approve else R.string.reject), color = if (approve) CccColors.Claude else CccColors.Error)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
