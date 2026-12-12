package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.SubagentOptions
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelChoicesTest {
    @Test
    fun `an agent's models read by the names ccc gives them`() {
        val options = SubagentOptions(models = listOf("", "inherit", "claude-opus-5-5"), modelLabels = mapOf("claude-opus-5-5" to "Opus 5.5"))
        assertEquals(
            listOf("" to "Same", "inherit" to "inherit", "claude-opus-5-5" to "Opus 5.5", "claude-gone-1" to "claude-gone-1"),
            modelChoices(options, "claude-gone-1", "Same"),
        )
    }

    @Test
    fun `an older ccc without names shows the ids`() {
        assertEquals(listOf("" to "Same", "sonnet" to "sonnet"), modelChoices(SubagentOptions(models = listOf("", "sonnet")), "sonnet", "Same"))
    }
}
