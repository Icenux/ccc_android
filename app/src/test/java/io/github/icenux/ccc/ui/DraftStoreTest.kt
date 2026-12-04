package io.github.icenux.ccc.ui

import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftStoreTest {
    @Test
    fun aDraftIsKeptPerConversation() {
        val drafts = DraftStore()
        drafts[3] = TextFieldValue("half a thought")
        assertEquals("half a thought", drafts[3].text)
        assertEquals("", drafts[4].text)
    }

    @Test
    fun anotherServersConversationOfTheSameNumberGetsNoDraft() {
        // Drafts are kept by the conversation's number: going over to another ccc forgets them.
        val drafts = DraftStore()
        drafts[3] = TextFieldValue("for the first computer")
        drafts.clear()
        assertEquals("", drafts[3].text)
    }
}
