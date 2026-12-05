package io.github.icenux.ccc.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.icenux.ccc.R
import io.github.icenux.ccc.data.LimitUsage
import io.github.icenux.ccc.data.Usage
import io.github.icenux.ccc.data.UsageWindow
import io.github.icenux.ccc.ui.theme.CccTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The limits the usage card draws: those that apply to the account now, as the alerts take them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UsageCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    @Test
    fun `the limits Anthropic lists as applying are shown, a model's own and the credits too`() {
        val usage = Usage(
            // ccc still sends the windows to a plan whose list has no active 5-hour limit.
            fiveHour = UsageWindow(64.0), sevenDay = UsageWindow(20.0),
            limits = listOf(
                LimitUsage(LimitUsage.SESSION, 64.0, active = false),
                LimitUsage(LimitUsage.WEEKLY, 20.0),
                LimitUsage(LimitUsage.WEEKLY_MODEL, 55.0, model = "Opus"),
                LimitUsage("monthly_spend", 10.0),
            ),
            credits = true,
        )
        compose.setContent { CccTheme { UsageCard(usage) } }
        compose.onNodeWithText(text(R.string.usage_five_hour)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.usage_seven_day)).assertExists()
        compose.onNodeWithText("Opus").assertExists()
        compose.onNodeWithText("55 %").assertExists()
        compose.onNodeWithText("monthly spend").assertExists()
        compose.onNodeWithText(text(R.string.usage_credits)).assertExists()
    }

    @Test
    fun `an older ccc without the list shows its windows`() {
        compose.setContent { CccTheme { UsageCard(Usage(fiveHour = UsageWindow(64.0), sevenDay = UsageWindow(38.0))) } }
        compose.onNodeWithText(text(R.string.usage_five_hour)).assertExists()
        compose.onNodeWithText(text(R.string.usage_seven_day)).assertExists()
        compose.onNodeWithText(text(R.string.usage_credits)).assertDoesNotExist()
    }
}
