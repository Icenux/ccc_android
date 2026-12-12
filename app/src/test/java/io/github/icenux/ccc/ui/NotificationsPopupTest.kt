package io.github.icenux.ccc.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.BellItem
import io.github.icenux.ccc.data.Waiting
import io.github.icenux.ccc.ui.theme.CccTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A tap on a line of the bell leads where it is dealt with (#130). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NotificationsPopupTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a finished conversation opens it, the update goes to the dashboard, nothing waiting says so`() {
        val opened = mutableListOf<Int>()
        var updates = 0
        compose.setContent {
            CccTheme {
                NotificationsPopup(
                    listOf(BellItem.NeedsYou(Waiting(5, "infra", "done", "done")), BellItem.Update("0.2.0")),
                    { _, _, _ -> }, onOpen = { opened += it }, onLimits = null, onUpdate = { updates++ }, onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("infra").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.update_notification_title)).performClick()
        assertEquals(listOf(5), opened)
        assertEquals(1, updates)
    }

    @Test
    fun `an empty bell says nothing waits`() {
        compose.setContent { CccTheme { NotificationsPopup(emptyList(), { _, _, _ -> }, {}, null, {}, {}) } }
        compose.onNodeWithText(compose.activity.getString(R.string.bell_empty)).assertExists()
    }
}
