package io.github.icenux.ccc.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.R
import io.github.icenux.ccc.ui.theme.CccTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The archive's two halves, conversations and notes, switched inside it (#129). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ArchiveSwitchTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the notes' archive switches to the conversations' one`() {
        var conversations = 0
        compose.setContent {
            CccTheme {
                NotesScreen(NotesState(archived = true, notes = emptyList()), SnackbarHostState(),
                    NotesActions({}, {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, {}, archiveConversations = { conversations++ }))
            }
        }
        val app = compose.activity
        compose.onNodeWithText(app.getString(R.string.notes)).assertIsSelected()
        compose.onNodeWithText(app.getString(R.string.conversations)).performClick()
        assertEquals(1, conversations)
    }

    @Test
    fun `the switch says which half is shown and goes to the other`() {
        val picked = mutableListOf<Boolean>()
        compose.setContent { CccTheme { ArchiveSwitch(notes = false, onSwitch = { picked += it }) } }
        val app = compose.activity
        compose.onNodeWithText(app.getString(R.string.conversations)).assertIsSelected().performClick()  // already shown: nothing
        compose.onNodeWithText(app.getString(R.string.notes)).performClick()
        assertEquals(listOf(true), picked)
    }
}
