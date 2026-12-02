package io.github.icenux.ccc.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A ccc (TUI) this phone is signed in to (#80): its address and this phone's token there. */
@Serializable
data class SavedServer(val server: String, val token: String) {
    /** What the server is called in the app: its host ("git.example.ts.net"), else the address as typed. */
    val label: String
        get() = CccApi.baseUrl(server)?.host?.takeIf { it.isNotEmpty() } ?: server.trim()

    /** One ccc is one origin: a new token for the same ccc replaces the old one instead of adding a second. */
    fun sameAs(other: String): Boolean = (Pairing.origin(server) ?: server.trim()) == (Pairing.origin(other) ?: other.trim())
}

/** The list of servers kept on the phone, as rules apart from where it is stored. */
object Servers {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SavedServer.serializer())

    fun decode(text: String?): List<SavedServer> =
        text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    fun encode(servers: List<SavedServer>): String = json.encodeToString(serializer, servers)

    /** [list] with [server] in it: in the place of the same ccc (its new token), else added at the end. */
    fun put(list: List<SavedServer>, server: SavedServer): List<SavedServer> {
        val i = list.indexOfFirst { it.sameAs(server.server) }
        return if (i < 0) list + server else list.toMutableList().apply { set(i, server) }
    }

    /** [list] without the ccc at [server]. */
    fun remove(list: List<SavedServer>, server: String): List<SavedServer> = list.filterNot { it.sameAs(server) }
}
