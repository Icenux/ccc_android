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

/** The limits the usage card draws: all that Anthropic lists for the account (#109). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UsageCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    @Test
    fun `every limit Anthropic lists is shown, a model's own with its model, and the credits (#109)`() {
        val usage = Usage(
            fiveHour = UsageWindow(64.0), sevenDay = UsageWindow(20.0),
            limits = listOf(
                // A Pro plan's 5-hour window while no session runs: listed, not binding now, still its limit.
                LimitUsage(LimitUsage.SESSION, 64.0, active = false),
                LimitUsage(LimitUsage.WEEKLY, 20.0),
                LimitUsage(LimitUsage.WEEKLY_MODEL, 55.0, active = false, model = "Opus"),
                LimitUsage("monthly_spend", 10.0),
            ),
            credits = true,
        )
        compose.setContent { CccTheme { UsageCard(usage) } }
        compose.onNodeWithText(text(R.string.usage_five_hour)).assertExists()
        compose.onNodeWithText(text(R.string.usage_seven_day)).assertExists()
        compose.onNodeWithText(text(R.string.usage_seven_day) + " · Opus").assertExists()
        compose.onNodeWithText("55 %").assertExists()
        compose.onNodeWithText("monthly spend").assertExists()
        compose.onNodeWithText(text(R.string.usage_credits)).assertExists()
    }

    @Test
    fun `the Analytics show each account's limits apart (#109)`() {
        val pro = io.github.icenux.ccc.data.Account("", "")
        val max = io.github.icenux.ccc.data.Account("work", "Work")
        val accounts = listOf(
            io.github.icenux.ccc.data.AccountUsage(pro, Usage(plan = "pro", limits = listOf(
                LimitUsage(LimitUsage.SESSION, 0.0, active = false), LimitUsage(LimitUsage.WEEKLY, 82.0))), isDefault = true),
            io.github.icenux.ccc.data.AccountUsage(max, Usage(plan = "max", planName = "Ultra", limits = listOf(
                LimitUsage(LimitUsage.WEEKLY, 12.0), LimitUsage(LimitUsage.WEEKLY_MODEL, 1.0, active = false, model = "Fable")))),
            io.github.icenux.ccc.data.AccountUsage(io.github.icenux.ccc.data.Account("old"), null),
        )
        compose.setContent {
            CccTheme { AnalyticsScreen(null, null, androidx.compose.material3.SnackbarHostState(), {}, { _, _ -> }, {}, accounts) }
        }
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.usage_limits_of, activity.getString(R.string.account_inherited) + " ★")).assertExists()
        compose.onNodeWithText(activity.getString(R.string.usage_limits_of, "Work")).assertExists()
        compose.onNodeWithText(activity.getString(R.string.usage_limits_of, "old")).assertExists()
        compose.onNodeWithText("82 %").assertExists()
        compose.onNodeWithText(text(R.string.usage_seven_day) + " · Fable").assertExists()
        compose.onNodeWithText(text(R.string.usage_unknown)).assertExists()
        compose.onNodeWithText("Ultra").assertExists()  // the plan's name, not the login's "max"
        compose.onNodeWithText("Pro").assertExists()
    }

    @Test
    fun `an older ccc without the list shows its windows`() {
        compose.setContent { CccTheme { UsageCard(Usage(fiveHour = UsageWindow(64.0), sevenDay = UsageWindow(38.0))) } }
        compose.onNodeWithText(text(R.string.usage_five_hour)).assertExists()
        compose.onNodeWithText(text(R.string.usage_seven_day)).assertExists()
        compose.onNodeWithText(text(R.string.usage_credits)).assertDoesNotExist()
    }
}
