package io.github.icenux.ccc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationTest {
    @Test
    fun theStartedConversationTakesTheSheetsPlace() {
        assertEquals(listOf<Screen>(Screen.Conversations), withoutNewConversation(listOf(Screen.Conversations, Screen.NewConversation)))
    }

    @Test
    fun aSheetLeftMeanwhileTakesNothingElseAway() {
        // Back while it was starting: the list alone is left, and stays.
        assertEquals(listOf<Screen>(Screen.Conversations), withoutNewConversation(listOf(Screen.Conversations)))
        val elsewhere = listOf(Screen.Conversations, Screen.Conversation(3))
        assertEquals(elsewhere, withoutNewConversation(elsewhere))
    }

    @Test
    fun theBottomScreenIsNeverTakenAway() {
        assertEquals(listOf<Screen>(Screen.NewConversation), withoutNewConversation(listOf(Screen.NewConversation)))
    }
}
