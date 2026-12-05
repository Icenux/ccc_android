package io.github.icenux.ccc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedTextTest {
    @Test
    fun `what is typed shows at once, a late echo of an earlier letter changes nothing`() {
        val field = TypedText("")
        field.type("a")
        field.type("ab")
        field.model("a")  // the model catching up
        assertEquals("ab", field.text)
        field.model("ab")
        assertEquals("ab", field.text)
    }

    @Test
    fun `a value the model set itself is taken`() {
        val field = TypedText("old")
        field.type("older")
        field.model("older")
        field.model("")  // another server: the filter is empty again
        assertEquals("", field.text)
    }

    @Test
    fun `an echo that skipped the letters between is still an echo`() {
        val field = TypedText("")
        field.type("a")
        field.type("ab")
        field.type("abc")
        field.model("abc")  // the flow keeps only the newest value
        assertEquals("abc", field.text)
        field.model("x")
        assertEquals("x", field.text)
    }
}
