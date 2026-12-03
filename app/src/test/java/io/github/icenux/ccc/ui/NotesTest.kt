package io.github.icenux.ccc.ui

import io.github.icenux.ccc.data.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class NotesTest {
    @Test
    fun theListShowsTheNotesNameNotTheStartOfItsText() {
        assertEquals("shopping", noteName(Note("shopping.md", title = "Shopping list")))
        assertEquals("ideas/api", noteName(Note("ideas/api.md", title = "# API")))
    }
}
