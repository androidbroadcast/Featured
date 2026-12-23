package dev.androidbroadcast.featured.sample

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.androidbroadcast.featured.exerciseEqualOverride
import dev.androidbroadcast.featured.exerciseInspector
import dev.androidbroadcast.featured.exerciseReadOnlyInspector
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h920dp-xhdpi")
class InspectorEditingTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @get:Rule val files = TemporaryFolder()

    @Test
    fun writesRequireBothTheProfileAndAStore() {
        ui.exerciseReadOnlyInspector(files.root.resolve("overrides.flags").absolutePath) { content ->
            ui.runOnIdle { ui.activity.setContent(content = content) }
        }
    }

    @Test
    fun allEightFlagsInOnePanel() {
        awaitText("Limit: 30")
        ui.exerciseInspector()
    }

    @Test
    fun equalOverrideUpdatesTheSourceAndLeavesTheSnapshotFrozen() = ui.exerciseEqualOverride(30)

    @Test
    @Config(qualifiers = "w320dp-h480dp-xhdpi")
    fun compactScreenCanReachRefreshAndInspectTheRemoteCandidate() {
        awaitText("Limit: 30")
        ui
            .onNodeWithTag("refresh")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Limit: 42").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        ui.onNodeWithText("Search flags").performTextReplacement("size")
        ui.onNodeWithText("42 · Remote").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Remote key size · present").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editsTwoModulesAndResetsOverridesHiddenBySearch() {
        awaitText("Limit: 30")
        click("Inspect feature flags")
        val search = ui.onNodeWithText("Search flags")
        search.performTextReplacement("promo.banner")
        ui.onNodeWithContentDescription("Override promo.banner").performClick()
        awaitText("true · Override")

        search.performTextReplacement("size")
        click("Edit override")
        val input = ui.onNodeWithText("Override value")
        input.performTextReplacement("2147483648")
        ui.onNodeWithText("Save").assertIsNotEnabled()
        input.performTextReplacement("6")
        click("Save")
        awaitText("6 · Override")
        click("Close inspector")
        awaitText("Limit: 6")

        click("Switch to Sam")
        awaitText("Account · Sam")
        awaitText("Limit: 6")
        click("Inspect feature flags")
        click("Overrides only")
        awaitText("true · Override")
        awaitText("6 · Override")

        search.performTextReplacement("size")
        click("Reset all")
        awaitText("Reset 2 overrides?")
        click("Reset")
        awaitText("No flags match the current filters.")
        search.performTextReplacement("")
        awaitText("No flags match the current filters.")
        click("Overrides only")
        search.performTextReplacement("size")
        awaitText("70 · Remote")
        click("Close inspector")
        awaitText("Limit: 70")
    }

    private fun click(label: String) {
        ui.onNodeWithText(label).performClick()
    }

    private fun awaitText(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }
}
