package io.github.icenux.ccc.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentRunsTest {
    private fun run(id: String, parent: String = "", start: String = "10:00:00", ms: Long = 1000, status: String = "done") =
        SubagentRun(id, parent, started = "2026-11-01T${start}Z", durationMs = ms, status = status)

    @Test
    fun theTreePutsEveryRunUnderItsParent() {
        val runs = listOf(run("a"), run("b", "a"), run("c"), run("d", "b"), run("lost", "gone"))
        assertEquals(listOf("a", "b", "d", "c", "lost"), SubagentTimeline.treeRows(runs).map { it.run.id })
    }

    @Test
    fun treeRowsCarryTheLinesAndWhatIsAboveThem() {
        val runs = listOf(run("a"), run("b", "a"), run("c"), run("d", "b"), run("e", "a"))
        val rows = SubagentTimeline.treeRows(runs)
        assertEquals(listOf("a", "b", "d", "e", "c"), rows.map { it.run.id })
        assertEquals(listOf("├─ ", "│  ├─ ", "│  │  └─ ", "│  └─ ", "└─ "), rows.map { it.prefix })
        assertEquals(listOf("a", "b"), rows[2].ancestors)
        assertEquals(listOf(true, true, false, false, false), rows.map { it.hasChildren })
    }

    @Test
    fun ticksAreRoundTimesFarEnoughApart() {
        val zone = java.time.ZoneOffset.UTC
        // 7 minutes over 500 dp: a minute's step, HH:MM, from the first whole minute after the start.
        val axis = Axis(java.time.Instant.parse("2026-11-01T14:26:38Z"), 7 * 60_000L)
        val ticks = SubagentTimeline.ticks(axis, 500f, zone)
        assertEquals(listOf("14:27", "14:28", "14:29", "14:30", "14:31", "14:32", "14:33"), ticks.map { it.label })
        assertEquals(22f / 420f, ticks.first().at, 0.001f)
        // 40 seconds over 400 dp: a 10 s step, with seconds.
        val short = SubagentTimeline.ticks(Axis(java.time.Instant.parse("2026-11-01T10:00:03Z"), 40_000L), 400f, zone)
        assertEquals(listOf("10:00:10", "10:00:20", "10:00:30", "10:00:40"), short.map { it.label })
    }

    @Test
    fun theAxisReachesTheLastEnd() {
        val axis = SubagentTimeline.axis(listOf(run("a", ms = 50_000), run("b", start = "10:00:25", ms = 75_000)))!!
        assertEquals(java.time.Instant.parse("2026-11-01T10:00:00Z"), axis.start)
        assertEquals(100_000L, axis.spanMs)
    }

    @Test
    fun barsShareOneAxisAndOverlapWhenRunsDid() {
        val bars = SubagentTimeline.bars(listOf(run("a", ms = 50_000), run("b", start = "10:00:25", ms = 75_000)))
        assertEquals(0f, bars.getValue("a").from, 0.001f)
        assertEquals(0.5f, bars.getValue("a").to, 0.001f)
        assertEquals(0.25f, bars.getValue("b").from, 0.001f)
        assertEquals(1f, bars.getValue("b").to, 0.001f)
        assertTrue(bars.getValue("b").from < bars.getValue("a").to)
    }

    @Test
    fun durationsAndTokensAreShort() {
        assertEquals("4.9 s", SubagentTimeline.duration(4941))
        assertEquals("7 min 3 s", SubagentTimeline.duration(423_000))
        assertEquals("950", SubagentTimeline.tokens(950))
        assertEquals("1.4k", SubagentTimeline.tokens(1400))
        assertEquals("186k", SubagentTimeline.tokens(186_400))
    }

    @Test
    fun theApiAnswerIsRead() {
        val text = """{"summary":{"total":1,"running":1,"errors":0,"span_ms":5000,"tokens":900},
            "runs":[{"id":"a1","parent_id":"","kind":"Explore","description":"Find","status":"running","started":"2026-11-01T10:00:00+00:00",
            "duration_ms":5000,"tokens":900,"tool_count":2,"model":"claude-sonnet-5-5","depth":1,"background":true,"new_field":1,
            "steps":[{"index":0,"tool":"Bash","arg":"ls","offset_ms":1200,"duration_ms":null,"error":"","agent_id":"b2"}]}]}"""
        val runs = Json { ignoreUnknownKeys = true }.decodeFromString(SubagentRuns.serializer(), text)
        assertEquals(1, runs.summary.running)
        assertTrue(runs.runs[0].running)
        assertEquals("b2", runs.runs[0].steps[0].agentId)
        assertEquals(null, runs.runs[0].steps[0].durationMs)
    }
}
