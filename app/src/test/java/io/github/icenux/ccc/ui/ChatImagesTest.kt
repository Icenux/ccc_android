package io.github.icenux.ccc.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.Message
import io.github.icenux.ccc.ui.theme.CccTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Images in a conversation (#113): the lines that name them, and the chat showing them as pictures. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ChatImagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val text = "What is wrong here?\n\n[Image: /home/user/.local/share/ccc/images/1/ab.png]\n[Image: /x/cd.jpg]"

    @Test
    fun `a message's image lines are its pictures, the rest is what was written`() {
        assertEquals(listOf("ab.png", "cd.jpg"), ChatImages.names(text))
        assertEquals("What is wrong here?", ChatImages.withoutImages(text))
        assertEquals(emptyList<String>(), ChatImages.names("[Image: relative.png] said in passing"))
        assertEquals("conversations/3/images/ab.png", ChatImages.sentPath(3, "ab.png"))
        assertEquals("conversations/3/messages/5/images/0", ChatImages.messagePath(3, 5, 0))
    }

    @Test
    fun `the chat shows the pictures of a message, not their lines`() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val png = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888).let { bitmap ->
            java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        compose.setContent {
            CccTheme {
                ProvideImages(ImageSource(1) { path -> asked.add(path); png }) {
                    ChatImageRow(listOf(ChatImages.sentPath(1, "ab.png"), ChatImages.messagePath(1, 0, 0)))
                }
            }
        }
        // The pictures are decoded off the main thread: waitForIdle alone may look before they are shown.
        val pictures = { compose.onAllNodesWithContentDescription(compose.activity.getString(R.string.image)).fetchSemanticsNodes().size }
        compose.waitUntil(10_000) { pictures() == 2 }
        assertEquals(2, pictures())
        assertEquals(listOf("conversations/1/images/ab.png", "conversations/1/messages/0/images/0"), synchronized(asked) { asked.sorted() })
        Message(0, "human", text).let { assertEquals(2, ChatImages.names(it.text).size) }
        compose.onNodeWithText("[Image:", substring = true).assertDoesNotExist()
    }
}
