package io.github.icenux.ccc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import io.github.icenux.ccc.data.Tick
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Elapsed
import io.github.icenux.ccc.data.SubagentRun
import io.github.icenux.ccc.data.SubagentRuns
import io.github.icenux.ccc.data.SubagentStep
import io.github.icenux.ccc.data.SubagentTimeline
import io.github.icenux.ccc.ui.theme.CccColors
import io.github.icenux.ccc.ui.theme.CccFonts
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The colour and the mark of a run's state: green done, red failed or cut off, amber running. */
private fun runColor(run: SubagentRun): Color = when {
    run.running -> CccColors.Amber
    run.failed -> CccColors.Red
    else -> CccColors.Claude
}

private fun runMark(run: SubagentRun): String = when {
    run.running -> "●"
    run.failed -> "✗"
    else -> "✓"
}

@Composable
private fun runStateText(run: SubagentRun): String = stringResource(
    when (run.status) {
        "running" -> R.string.run_running
        "error" -> R.string.run_error
        "stopped" -> R.string.run_stopped
        else -> R.string.run_done
    },
)

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

private fun startText(run: SubagentRun): String = Elapsed.instant(run.started)?.let { clock.format(it) } ?: "–"

@Composable
private fun StateBadge(run: SubagentRun, size: Int = 34) {
    val color = runColor(run)
    Box(
        Modifier.size(size.dp).background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp)).border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) { Text(runMark(run), color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
}

@Composable
private fun LiveChip() = CccChip(stringResource(R.string.runs_live), color = CccColors.Amber, dot = true)

@Composable
private fun SummaryRow(runs: SubagentRuns) {
    val s = runs.summary
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        SumStat(s.total.toString(), stringResource(R.string.runs_sum_total), Modifier.weight(1f))
        SumStat(s.running.toString(), stringResource(R.string.runs_sum_running), Modifier.weight(1f), if (s.running > 0) CccColors.Amber else CccColors.Text)
        SumStat(s.errors.toString(), stringResource(R.string.runs_sum_errors), Modifier.weight(1f), if (s.errors > 0) CccColors.Red else CccColors.Text)
        SumStat(SubagentTimeline.duration(s.spanMs), stringResource(R.string.runs_sum_time), Modifier.weight(1.3f))
        SumStat(SubagentTimeline.tokens(s.tokens), stringResource(R.string.runs_sum_tokens), Modifier.weight(1f))
    }
}

@Composable
private fun SumStat(value: String, label: String, modifier: Modifier, color: Color = CccColors.Text) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = CccColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How much wider than the screen the timeline can be (+ / −, as in the TUI). */
private val ZOOMS = listOf(1, 2, 4, 8)

/**
 * The Subagents page of a conversation's overview (ccc #286, #353): what its subagents did, as the TUI shows it —
 * the counts, a timeline with times above it, the conversation itself on top and the tree of runs under it
 * (a run's own runs fold away), each with its bar, state, time and tokens. A tap opens the run. Live while one runs.
 */
@Composable
fun SubagentsPage(state: RunsState?, onOpen: (SubagentRun) -> Unit) {
    val runs = state?.runs
    when {
        runs == null && state?.failed == true ->
            Text(stringResource(R.string.runs_unavailable), color = CccColors.Muted, modifier = Modifier.padding(16.dp))
        runs == null -> ShimmerBlock(Modifier.padding(16.dp), height = 120.dp)
        runs.runs.isEmpty() -> Text(stringResource(R.string.runs_empty), color = CccColors.Muted, modifier = Modifier.padding(16.dp))
        else -> RunTree(runs, onOpen)
    }
}

@Composable
private fun RunTree(runs: SubagentRuns, onOpen: (SubagentRun) -> Unit) {
    val rows = remember(runs) { SubagentTimeline.treeRows(runs.runs) }
    val bars = remember(runs) { SubagentTimeline.bars(runs.runs) }
    val axis = remember(runs) { SubagentTimeline.axis(runs.runs) }
    var zoom by rememberSaveable { mutableIntStateOf(0) }
    var allFolded by rememberSaveable { mutableStateOf(false) }
    var folded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val scroll = rememberScrollState()
    val shown = if (allFolded) emptyList() else rows.filter { row -> row.ancestors.none { it in folded } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val axisWidth = (maxWidth - 32.dp) * ZOOMS[zoom]
        val ticks = remember(axis, axisWidth) { axis?.let { SubagentTimeline.ticks(it, axisWidth.value) }.orEmpty() }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "summary") {
                Column {
                    SummaryRow(runs)
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Caption(stringResource(R.string.runs_axis), Modifier.weight(1f))
                        if (runs.summary.running > 0) { LiveChip(); Spacer(Modifier.width(10.dp)) }
                        ZoomButton("−", stringResource(R.string.runs_zoom_out), zoom > 0) { zoom-- }
                        Text("×${ZOOMS[zoom]}", Modifier.width(36.dp), style = MaterialTheme.typography.labelMedium, color = CccColors.Dim,
                            fontFamily = CccFonts.Mono, textAlign = TextAlign.Center)
                        ZoomButton("+", stringResource(R.string.runs_zoom_in), zoom < ZOOMS.lastIndex) { zoom++ }
                    }
                }
            }
            item(key = "axis") { AxisTimes(ticks, axisWidth, scroll) }
            item(key = "main") {
                val running = runs.summary.running > 0
                TreeLine(
                    prefix = "",
                    name = {
                        Text(stringResource(R.string.runs_main_conversation), style = MaterialTheme.typography.labelLarge, color = CccColors.Dim,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                    },
                    foldable = true, isFolded = allFolded, onFold = { allFolded = !allFolded },
                    mark = if (running) "●" else "✓", color = if (running) CccColors.Amber else CccColors.Dim,
                    time = SubagentTimeline.duration(axis?.spanMs ?: runs.summary.spanMs), tokens = "–",
                    bar = io.github.icenux.ccc.data.Bar(0f, 1f), barColor = CccColors.LineBright,
                    ticks = ticks, axisWidth = axisWidth, scroll = scroll, onClick = null,
                )
            }
            items(shown, key = { "run:${it.run.id}" }) { row ->
                val run = row.run
                val unnamed = stringResource(R.string.run_kind_unknown)
                TreeLine(
                    prefix = row.prefix,
                    name = {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = CccColors.Text)) { append(run.kind.ifBlank { unnamed }) }
                                if (run.description.isNotBlank()) withStyle(SpanStyle(color = CccColors.Dim)) { append(" · " + run.description) }
                            },
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    foldable = row.hasChildren, isFolded = run.id in folded,
                    onFold = { folded = if (run.id in folded) folded - run.id else folded + run.id },
                    mark = runMark(run), color = runColor(run),
                    time = SubagentTimeline.duration(run.durationMs), tokens = SubagentTimeline.tokens(run.tokens),
                    bar = bars[run.id], barColor = runColor(run),
                    ticks = ticks, axisWidth = axisWidth, scroll = scroll, onClick = { onOpen(run) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun ZoomButton(label: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier.size(30.dp).clip(shape).border(1.dp, CccColors.Line, shape).clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) CccColors.Text else CccColors.Faint, style = MaterialTheme.typography.titleMedium) }
}

private val TREE_COLUMN = 9.dp
private val ROW_PADDING = 5.dp
private val NAME_HEIGHT = 28.dp

/**
 * The tree's lines in front of a run (its [prefix], one [column] per character as [SubagentTimeline.treeRows] gives
 * them): │ and ├ go through the whole row so that they meet the rows above and below, └ stops at the name.
 */
private fun Modifier.treeGuides(prefix: String, column: Dp): Modifier = drawBehind {
    val w = column.toPx()
    val mid = (ROW_PADDING + NAME_HEIGHT / 2).toPx()
    val stroke = 1.dp.toPx()
    prefix.forEachIndexed { i, c ->
        val x = i * w + w / 2
        when (c) {
            '│' -> drawLine(CccColors.LineBright, Offset(x, 0f), Offset(x, size.height), stroke)
            '├', '└' -> {
                drawLine(CccColors.LineBright, Offset(x, 0f), Offset(x, if (c == '├') size.height else mid), stroke)
                drawLine(CccColors.LineBright, Offset(x, mid), Offset(x + w * 1.6f, mid), stroke)
            }
        }
    }
}

/** The thin lines down from the times, drawn behind a whole row so that they go on from row to row. */
private fun Modifier.tickLines(ticks: List<Tick>, axisWidth: Dp, scroll: ScrollState): Modifier = drawBehind {
    val width = axisWidth.toPx()
    ticks.forEach { tick ->
        val x = tick.at * width - scroll.value
        if (x in 0f..size.width) drawLine(CccColors.Line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
    }
}

/** The times above the axis, each centred over its line. */
@Composable
private fun AxisTimes(ticks: List<Tick>, axisWidth: Dp, scroll: ScrollState) {
    Box(Modifier.fillMaxWidth().clipToBounds().horizontalScroll(scroll)) {
        Box(Modifier.width(axisWidth).height(20.dp)) {
            ticks.forEach { tick ->
                Text(
                    tick.label,
                    Modifier.layout { measurable, constraints ->
                        val p = measurable.measure(constraints.copy(minWidth = 0))
                        // Centred over its line, but not past either end of the axis.
                        val x = (tick.at * axisWidth.toPx() - p.width / 2f).coerceIn(0f, (axisWidth.toPx() - p.width).coerceAtLeast(0f))
                        layout(0, p.height) { p.place(x.toInt(), 0) }
                    },
                    style = MaterialTheme.typography.labelSmall, color = CccColors.Dim, fontFamily = CccFonts.Mono, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** One row of the tree: its lines, name, fold arrow, state, time and tokens; under it the bar on the common axis. */
@Composable
private fun TreeLine(
    prefix: String,
    name: @Composable () -> Unit,
    foldable: Boolean,
    isFolded: Boolean,
    onFold: () -> Unit,
    mark: String,
    color: Color,
    time: String,
    tokens: String,
    bar: io.github.icenux.ccc.data.Bar?,
    barColor: Color,
    ticks: List<Tick>,
    axisWidth: Dp,
    scroll: ScrollState,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val column = TREE_COLUMN
    Column(
        modifier
            .fillMaxWidth()
            .tickLines(ticks, axisWidth, scroll)
            .treeGuides(prefix, column)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = ROW_PADDING),
    ) {
        Row(Modifier.height(NAME_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            if (prefix.isNotEmpty()) Spacer(Modifier.width(column * prefix.length))
            Box(Modifier.weight(1f)) { name() }
            if (foldable) {
                Icon(
                    if (isFolded) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                    stringResource(if (isFolded) R.string.runs_expand else R.string.runs_collapse),
                    Modifier.size(28.dp).clip(RoundedCornerShape(4.dp)).clickable(onClick = onFold).padding(4.dp),
                    tint = CccColors.Dim,
                )
            }
            Text(mark, Modifier.width(18.dp), color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(time, Modifier.width(76.dp), style = MaterialTheme.typography.labelMedium, color = CccColors.Text, fontFamily = CccFonts.Mono,
                textAlign = TextAlign.End, maxLines = 1)
            Text(tokens, Modifier.width(46.dp), style = MaterialTheme.typography.labelMedium, color = CccColors.Dim, fontFamily = CccFonts.Mono,
                textAlign = TextAlign.End, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().clipToBounds().horizontalScroll(scroll)) {
            Box(Modifier.width(axisWidth).height(10.dp)) {
                if (bar != null) {
                    Box(
                        Modifier
                            .offset(x = axisWidth * bar.from)
                            .width(axisWidth * (bar.to - bar.from).coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(barColor, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

/** One run: its state, the Prompt it was given, the Steps it took and its Result. */
@Composable
fun SubagentRunScreen(conversationName: String, state: RunsState?, onBack: () -> Unit, onOpenRun: (String) -> Unit) {
    val run = state?.run ?: state?.runs?.runs?.firstOrNull { it.id == state.runId }
    var tab by rememberSaveable { mutableIntStateOf(1) }
    Column(Modifier.fillMaxSize()) {
        HudHeader(run?.description?.ifBlank { run.kind } ?: stringResource(R.string.runs_title), conversationName, onBack, actions = {
            if (run?.running == true) LiveChip()
        })
        if (run == null) {
            ShimmerBlock(Modifier.padding(16.dp), height = 120.dp)
            return@Column
        }
        val parent = state?.runs?.runs?.firstOrNull { it.id == run.parentId }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "state") {
                HudPanel(accent = runColor(run), glow = run.running, contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StateBadge(run, 44)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(runStateText(run).uppercase(), color = runColor(run), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.run_by, parent?.description?.ifBlank { parent.kind } ?: stringResource(R.string.run_by_conversation)),
                                style = MaterialTheme.typography.labelMedium, color = CccColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Fact(startText(run), stringResource(R.string.run_started), Modifier.weight(1f))
                        Fact(SubagentTimeline.duration(run.durationMs), stringResource(R.string.run_took), Modifier.weight(1f))
                        Fact(run.toolCount.toString(), stringResource(R.string.run_tools), Modifier.weight(0.8f))
                        Fact(SubagentTimeline.tokens(run.tokens), stringResource(R.string.run_tokens), Modifier.weight(0.9f))
                    }
                    if (run.model.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("${stringResource(R.string.run_model)}: ${run.model}", style = MaterialTheme.typography.labelMedium, color = CccColors.Faint, fontFamily = CccFonts.Mono)
                    }
                }
            }
            item(key = "tabs") {
                Segments(listOf(R.string.run_tab_prompt, R.string.run_tab_steps, R.string.run_tab_result), tab) { tab = it }
            }
            when (tab) {
                0 -> item(key = "prompt") { TextBlock(run.prompt.ifBlank { "–" }) }
                2 -> item(key = "result") { TextBlock(run.result.ifBlank { stringResource(R.string.run_no_result) }) }
                else -> {
                    if (run.steps.isEmpty()) item(key = "no-steps") { Text(stringResource(R.string.run_no_steps), color = CccColors.Muted) }
                    items(run.steps, key = { "step:${it.index}" }) { step -> StepRow(step, onOpenRun) }
                }
            }
        }
    }
}

@Composable
private fun Fact(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = CccColors.Text, fontFamily = CccFonts.Mono, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = CccColors.Faint, maxLines = 1)
    }
}

@Composable
private fun Segments(labels: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(shape).background(CccColors.Surface, shape).border(1.dp, CccColors.Line, shape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(if (on) CccColors.Cyan else Color.Transparent).clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = if (on) CccColors.Background else CccColors.Dim) }
        }
    }
}

@Composable
private fun TextBlock(text: String) {
    HudPanel(accent = CccColors.Line, brackets = false, contentPadding = PaddingValues(14.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = CccColors.Text)
    }
}

/** A step: when (since the start), the tool, its argument and how long; an error in red, an `Agent` step leads on. */
@Composable
private fun StepRow(step: SubagentStep, onOpenRun: (String) -> Unit) {
    val nested = step.agentId.isNotEmpty()
    val color = when {
        step.error.isNotEmpty() -> CccColors.Red
        nested -> CccColors.Amber
        else -> CccColors.Text
    }
    HudPanel(
        accent = if (step.error.isNotEmpty()) CccColors.Red else CccColors.Line,
        brackets = false,
        onClick = if (nested) ({ onOpenRun(step.agentId) }) else null,
        contentPadding = PaddingValues(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("+${SubagentTimeline.duration(step.offsetMs)}", style = MaterialTheme.typography.labelMedium, color = CccColors.Faint, fontFamily = CccFonts.Mono, modifier = Modifier.width(64.dp))
            Column(Modifier.weight(1f)) {
                Text(step.tool, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
                if (step.arg.isNotEmpty()) Text(step.arg, style = MaterialTheme.typography.labelMedium, color = CccColors.Dim, fontFamily = CccFonts.Mono, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (step.error.isNotEmpty()) Text(step.error, style = MaterialTheme.typography.labelMedium, color = CccColors.Red, fontFamily = CccFonts.Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nested) Text(stringResource(R.string.run_step_nested), style = MaterialTheme.typography.labelMedium, color = CccColors.Amber)
            }
            Text(step.durationMs?.let { SubagentTimeline.duration(it) } ?: "…", style = MaterialTheme.typography.labelMedium, color = CccColors.Dim, fontFamily = CccFonts.Mono)
        }
    }
}
