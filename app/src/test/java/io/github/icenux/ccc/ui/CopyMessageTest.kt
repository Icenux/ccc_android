package io.github.icenux.ccc.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Message
import io.github.icenux.ccc.ui.theme.CccTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A message of the conversation can be copied whole (#139). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CopyMessageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the copy button puts the whole message on the clipboard`() {
        val reply = "Rate limiting added:\n- `GET /orders` allows 60 requests a minute"
        val state = ConversationState(1, messages = listOf(Message(0, "assistant_text", reply, "2026-10-21T18:13:00+00:00")))
        val actions = ConversationActions(
            back = {}, send = { _, _ -> }, retry = {}, loadOlder = {}, decide = { _, _, _ -> }, archive = {}, delete = {},
            setGroup = {}, rename = {}, export = {}, usePreset = { _, _ -> }, mention = {}, tasks = {}, agents = {}, terminal = {},
        )
        compose.setContent { CccTheme { ConversationScreen(state, emptyList(), emptyList(), false, SnackbarHostState(), actions) } }
        compose.onAllNodesWithContentDescription(compose.activity.getString(R.string.copy_message)).onFirst().performClick()
        compose.waitForIdle()
        val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(reply, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }
}
