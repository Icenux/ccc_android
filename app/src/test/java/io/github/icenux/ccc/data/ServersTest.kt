package io.github.icenux.ccc.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServersTest {
    private val settings = Settings(ApplicationProvider.getApplicationContext())

    @Test
    fun `a new ccc is added, a new token for the same one replaces it`() {
        val a = SavedServer("https://a.example:8443", "t1")
        val b = SavedServer("b.example:8443", "t2")
        val list = Servers.put(Servers.put(emptyList(), a), b)
        assertEquals(listOf(a, b), list)
        val again = Servers.put(list, SavedServer("https://a.example:8443/", "t3"))
        assertEquals(listOf("t3", "t2"), again.map { it.token })
        assertEquals(listOf(b), Servers.remove(again, "a.example:8443"))
        assertEquals("b.example", b.label)
        assertEquals(again, Servers.decode(Servers.encode(again)))
        assertEquals(emptyList<SavedServer>(), Servers.decode("not json"))
    }

    @Test
    fun `the phone keeps every server it signed in to and the one in use`() {
        settings.save("a.example:8443", "t1")
        settings.save("b.example:8443", "t2")
        assertEquals(listOf("a.example", "b.example"), settings.servers.map { it.label })
        assertEquals("b.example:8443", settings.server)
        settings.save("a.example:8443", "t1")
        assertEquals("t1", settings.token)
        assertEquals(2, settings.servers.size)
    }

    @Test
    fun `signing out forgets only the server in use`() {
        settings.save("a.example:8443", "t1")
        settings.save("b.example:8443", "t2")
        settings.swipeTabs = true
        settings.clear()
        assertEquals(listOf("a.example"), settings.servers.map { it.label })
        assertTrue(settings.swipeTabs)
        settings.forget("a.example:8443")
        assertEquals(emptyList<SavedServer>(), settings.servers)
    }
}
