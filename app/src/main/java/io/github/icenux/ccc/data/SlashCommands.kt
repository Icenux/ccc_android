package io.github.icenux.ccc.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Claude Code command typed with a leading slash; [name] has no slash. [argumentHint] is what goes after it
 * ("<question>"), as Claude Code itself describes it (Icenux/ccc_android#132).
 */
@Serializable
data class SlashCommand(
    val name: String,
    val description: String = "",
    @SerialName("argument_hint") val argumentHint: String = "",
    val aliases: List<String> = emptyList(),
)

/**
 * The commands a conversation's message can use (GET /conversations/{id}/commands): Claude Code's own list for the
 * conversation's folder and way of delivery. [fromClaude] false: ccc couldn't ask Claude Code (or is older), the
 * list is only a guess and a command it lacks may still exist.
 */
@Serializable
data class SlashCommandList(
    val commands: List<SlashCommand> = emptyList(),
    @SerialName("from_claude") val fromClaude: Boolean = false,
)

/** The commands offered when the message starts with "/". */
object SlashCommands {
    /** An older ccc that doesn't list them: commands every Claude Code has had. */
    val OLDER_CCC = SlashCommandList(
        listOf("compact", "context", "usage", "model", "init", "review", "clear").map { SlashCommand(it) }, fromClaude = false,
    )

    /** Commands whose name or an alias starts with [query] (what follows the slash): by name first, in the list's order. */
    fun matching(commands: List<SlashCommand>, query: String): List<SlashCommand> {
        val q = query.lowercase()
        val byName = commands.filter { it.name.lowercase().startsWith(q) }
        return byName + commands.filter { it !in byName && it.aliases.any { alias -> alias.lowercase().startsWith(q) } }
    }

    /** The command named [name] or with that alias; null when the list has none. */
    fun find(commands: List<SlashCommand>, name: String): SlashCommand? =
        commands.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: commands.firstOrNull { c -> c.aliases.any { it.equals(name, ignoreCase = true) } }
}

/** What to say under the message box about the command being written (after its name and a space). */
sealed interface SlashHint {
    /** A known command: how it is used ("/btw <question>") and what it does. */
    data class Usage(val command: SlashCommand, val typedName: String) : SlashHint

    /** Claude Code named its commands and this isn't one: it would answer that it doesn't know it. */
    data class Unknown(val name: String) : SlashHint
}

/**
 * The hint for a message that is a command with its arguments being written ("/btw what…"): null while the name is
 * still being typed (the menu shows then), for a normal message, or for a known command that takes nothing.
 */
fun slashHint(text: String, list: SlashCommandList): SlashHint? {
    if (!text.startsWith("/")) return null
    val name = text.substring(1).takeWhile { !it.isWhitespace() }
    if (name.isEmpty() || name.length + 1 == text.length) return null
    val command = SlashCommands.find(list.commands, name)
    return when {
        command != null -> SlashHint.Usage(command, name)
        list.fromClaude && name.all { it.isLetterOrDigit() || it in "-_:." } -> SlashHint.Unknown(name)
        else -> null
    }
}

/** The command being typed: the text after the leading slash when the whole message is still one word, else null. */
fun slashQuery(text: String): String? {
    if (!text.startsWith("/")) return null
    val query = text.substring(1)
    return query.takeUnless { q -> q.any { it.isWhitespace() } }
}

/** How Claude Code's own bookkeeping lines in a transcript are shown in the chat — from an older ccc, which sends them
 * as the person's message; a newer one sends them as messages of kind "command" and "command_output". */
sealed interface CommandLine {
    /** A command you ran: "/clear", "/model opus". */
    data class Ran(val text: String) : CommandLine

    /** What a command printed. */
    data class Output(val text: String) : CommandLine

    /** Only a note for Claude (the "run directly in Claude Code" caveat) or an empty output: nothing to show. */
    data object Hidden : CommandLine
}

private val NAME = Regex("<command-name>\\s*(.*?)\\s*</command-name>", RegexOption.DOT_MATCHES_ALL)
private val ARGS = Regex("<command-args>\\s*(.*?)\\s*</command-args>", RegexOption.DOT_MATCHES_ALL)
private val STDOUT = Regex("<local-command-stdout>(.*?)</local-command-stdout>", RegexOption.DOT_MATCHES_ALL)

/** What a user line is when it is a slash command or its output (as Claude Code writes them); null for a normal message. */
fun commandLine(text: String): CommandLine? {
    val trimmed = text.trimStart()
    NAME.find(trimmed)?.takeIf { trimmed.startsWith("<command-") }?.let { name ->
        val args = ARGS.find(trimmed)?.groupValues?.get(1).orEmpty()
        return CommandLine.Ran(listOf(name.groupValues[1], args).filter { it.isNotEmpty() }.joinToString(" "))
    }
    if (trimmed.startsWith("<local-command-caveat>")) return CommandLine.Hidden
    if (trimmed.startsWith("<local-command-stdout>") || trimmed.startsWith("<local-command-stderr>")) {
        val out = STDOUT.find(trimmed)?.groupValues?.get(1)
            ?: trimmed.substringAfter('>').substringBeforeLast("</local-command-", trimmed.substringAfter('>'))
        val clean = Ansi.strip(out).trim()
        return if (clean.isEmpty()) CommandLine.Hidden else CommandLine.Output(clean)
    }
    return null
}
