package io.github.icenux.ccc.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountsTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun accountsAndTheirColoursAreRead() {
        val read = json.decodeFromString(Accounts.serializer(), """
            {"accounts": [{"name": "", "label": "", "kind": "claude", "color": null},
                          {"name": "work", "label": "work", "kind": "claude", "color": "#5fd75f"}],
             "default": "work"}
        """)
        assertEquals("work", read.default)
        assertNull(read.accounts[0].argb)
        assertEquals(0xFF5FD75F.toInt(), read.accounts[1].argb)
    }

    @Test
    fun groupColoursAreOptional() {
        val group = json.decodeFromString(LaunchGroup.serializer(),
            """{"key": "model", "title": "Model", "exclusive": true, "required": false, "options": [], "color": "#5f87ff"}""")
        assertEquals(0xFF5F87FF.toInt(), group.argb)
        val older = json.decodeFromString(LaunchGroup.serializer(),
            """{"key": "model", "title": "Model", "exclusive": true, "required": false, "options": []}""")
        assertNull(older.argb)
    }

    @Test
    fun theAccountIsLeftOutAsNullForTheDefaultOne() {
        val body = json.encodeToString(NewConversation.serializer(), NewConversation("/p", options = emptyList()))
        assertTrue("\"account\":null" in body)
        val chosen = json.encodeToString(NewConversation.serializer(), NewConversation("/p", options = emptyList(), account = ""))
        assertTrue("\"account\":\"\"" in chosen)
    }

    @Test
    fun aFolderIsAllowedInsideAnAllowedOneOnly() {
        val allowed = listOf("/home/me/projekty")
        assertTrue(insideAllowed("/home/me/projekty", allowed))
        assertTrue(insideAllowed("/home/me/projekty/shop/", allowed))
        assertFalse(insideAllowed("/home/me/projekty-evil", allowed))
        assertFalse(insideAllowed("/home/me", allowed))
        assertFalse(insideAllowed("/tmp", emptyList()))
        // ~, .. and relative paths are resolved by the server, which decides.
        assertTrue(insideAllowed("~/projekty/shop", allowed))
        assertTrue(insideAllowed("/home/me/projekty/../x", allowed))
    }
}
