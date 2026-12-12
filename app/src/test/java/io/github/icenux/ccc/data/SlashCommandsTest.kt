package io.github.icenux.ccc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandsTest {
    @Test
    fun `the menu opens for a message that is only a slash word`() {
        assertEquals("", slashQuery("/"))
        assertEquals("co", slashQuery("/co"))
        assertNull(slashQuery("/model opus"))
        assertNull(slashQuery("hello /co"))
        assertNull(slashQuery(""))
    }

    private val list = SlashCommandList(listOf(
        SlashCommand("compact", "Free up context", "<instructions>"),
        SlashCommand("context", "Show current context usage"),
        SlashCommand("usage", "Show plan usage", aliases = listOf("cost")),
        SlashCommand("btw", "Ask aside", "<question>"),
    ), fromClaude = true)

    @Test
    fun `commands are matched by their name first, then by an alias`() {
        assertEquals(listOf("compact", "context", "usage"), SlashCommands.matching(list.commands, "co").map { it.name })
        assertTrue(SlashCommands.matching(list.commands, "zzz").isEmpty())
        assertEquals(list.commands, SlashCommands.matching(list.commands, ""))
        assertEquals("usage", SlashCommands.find(list.commands, "COST")?.name)
    }

    @Test
    fun `while the arguments are written, the hint says how the command is used or that Claude Code lacks it`() {
        assertNull(slashHint("/bt", list))  // the name is still being typed: the menu shows
        assertEquals(SlashHint.Usage(list.commands[3], "btw"), slashHint("/btw ", list))
        assertEquals(SlashHint.Usage(list.commands[2], "cost"), slashHint("/cost now", list))
        assertEquals(SlashHint.Unknown("nope"), slashHint("/nope x", list))
        assertNull(slashHint("/nope x", list.copy(fromClaude = false)))  // only a guess: it may exist
        assertNull(slashHint("/usr/bin is a folder", list.copy(commands = emptyList())))
        assertNull(slashHint("hello /btw x", list))
    }

    @Test
    fun `ccc's list reads with what goes after each command`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val read = json.decodeFromString<SlashCommandList>(
            """{"commands": [{"name": "model", "description": "Set the AI model", "argument_hint": "<model>", "aliases": ["m"],
               "new_field": 1}], "from_claude": true}""",
        )
        assertEquals(SlashCommandList(listOf(SlashCommand("model", "Set the AI model", "<model>", listOf("m"))), true), read)
    }

    @Test
    fun `a command run in Claude Code reads as the command, with its arguments`() {
        val clear = "<command-name>/clear</command-name>\n            <command-message>clear</command-message>\n            <command-args></command-args>"
        assertEquals(CommandLine.Ran("/clear"), commandLine(clear))
        val model = "<command-name>/model</command-name>\n<command-message>model</command-message>\n<command-args>opus</command-args>"
        assertEquals(CommandLine.Ran("/model opus"), commandLine(model))
    }

    @Test
    fun `the output is shown and the caveat or an empty output is not`() {
        assertEquals(CommandLine.Output("Set model to opus"), commandLine("<local-command-stdout>\u001B[1mSet model to opus\u001B[22m</local-command-stdout>"))
        assertEquals(CommandLine.Hidden, commandLine("<local-command-stdout></local-command-stdout>"))
        assertEquals(CommandLine.Hidden, commandLine("<local-command-caveat>Caveat: not a request</local-command-caveat>"))
    }

    @Test
    fun `a normal message is none of these`() {
        assertNull(commandLine("please run /clear for me"))
        assertNull(commandLine("<b>bold</b> text"))
    }
}
