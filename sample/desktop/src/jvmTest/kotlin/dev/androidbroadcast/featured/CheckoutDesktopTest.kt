package dev.androidbroadcast.featured

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

class CheckoutDesktopTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun independentAccountsAndFrozenValues() {
        ui.setContent { SampleApp() }
        awaitText("Limit: 40")
        click("Freeze current limit")
        awaitText("Snapshot: 40 · DEFAULT")
        click("Fetch")
        awaitText("Fetch · success")
        ui.onNodeWithTag("limit").assertTextEquals("Limit: 40")
        click("Activate")
        awaitText("Limit: 42")
        ui.onNodeWithTag("new-checkout").assertIsDisplayed()
        ui.onNodeWithText("Snapshot: 40 · DEFAULT").assertExists()
        click("Switch to Sam")
        awaitText("Limit: 70")
        ui.onNodeWithText("Snapshot: 40 · DEFAULT").assertDoesNotExist()
        click("Refresh")
        awaitText("Limit: 71")
        click("Switch to Alex")
        awaitText("Limit: 42")
        ui.onNodeWithText("Set limit to 6").assertDoesNotExist()
    }

    private fun click(label: String) {
        ui.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
