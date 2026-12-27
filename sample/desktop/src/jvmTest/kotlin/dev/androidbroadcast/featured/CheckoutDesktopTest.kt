@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.overrides
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CheckoutDesktopTest {
    @get:Rule val ui = createComposeRule()

    @get:Rule val files = TemporaryFolder()

    @Test
    fun writesRequireBothTheProfileAndAStore() {
        ui.exerciseReadOnlyInspector(files.root.resolve("overrides.flags").absolutePath) { ui.setContent(it) }
    }

    @Test
    fun allEightFlagsInOnePanel() {
        val store = FeaturedOverrides(FileOverrideStorage(files.root.resolve("overrides.flags").absolutePath))
        ui.setContent { DebugSampleApp(store) }
        awaitText("Limit: 40")
        ui.exerciseInspector()
    }

    @Test
    fun detailsAndFeatureFilters() {
        val store = FeaturedOverrides(FileOverrideStorage(files.root.resolve("overrides.flags").absolutePath))
        ui.setContent { DebugSampleApp(store) }
        awaitText("Limit: 40")
        ui.exerciseFlagDetails(40)
    }

    @Test
    fun equalOverrideUpdatesTheSourceAndLeavesTheSnapshotFrozen() {
        val store = FeaturedOverrides(FileOverrideStorage(files.root.resolve("overrides.flags").absolutePath))
        ui.setContent { DebugSampleApp(store) }
        ui.exerciseEqualOverride(40)
    }

    @Test
    fun landscapeSearchKeepsTheFirstMatchBesideTheFieldWhenHeightIsLimited() {
        val limit = generatedParam("checkout.limit", 40)
        val group = object : ConfigGroup<Unit>({ Unit }, { listOf(limit) }) {}
        val session = runBlocking { Featured.create() }
        session.use {
            ui.setContent {
                FeatureFlagsDebugScreen(session.configValues, mapOf("Checkout" to group), Modifier.requiredSize(740.dp, 92.dp))
            }
            val search = ui.onNodeWithText("Search flags")
            search.performTextReplacement("limit")
            val match = ui.onNodeWithTag("featured-flag:checkout.limit").assertIsDisplayed()
            check(match.fetchSemanticsNode().boundsInRoot.left >= search.fetchSemanticsNode().boundsInRoot.right)
        }
    }

    @Test
    fun wideScreenKeepsTheListActiveBesideTheCardAndRetriesFailedWrites() {
        val locked = generatedParam("locked", false, fixed = true)
        val title = generatedParam("title", "Pay")
        val group = object : ConfigGroup<Unit>({ Unit }, { listOf(locked, title) }) {}
        val store = FeaturedOverrides(FailFirstWrite())
        val session = runBlocking { Featured.create { overrides(store) } }
        session.use {
            ui.setContent {
                FeatureFlagsDebugScreen(session.configValues, mapOf("Checkout" to group), Modifier.requiredSize(900.dp, 600.dp))
            }
            ui.onNodeWithTag("featured-flag:locked").performClick()
            ui.onNodeWithText("Forced").assertIsDisplayed()
            ui.onNodeWithContentDescription("Override locked").assertDoesNotExist()
            ui.onNodeWithText("Edit override").assertDoesNotExist()
            ui.onNodeWithTag("featured-flag:title").performClick()
            ui.onNodeWithTag("featured-details:locked").assertDoesNotExist()
            ui.onNodeWithTag("featured-current").assertTextEquals("Pay")
            ui.onNodeWithText("Edit override").performClick()
            val draft = "  First line\nSecond line\nThird line"
            ui.onNodeWithText("Override value").performTextReplacement(draft)
            ui.onNodeWithText("Save").performClick()
            awaitText("Couldn't save title. Disk full")
            ui.onNodeWithText(draft).assertExists()
            check(session.configValues[title] == "Pay")
            ui.onNodeWithText("Save").performClick()
            awaitText("Override")
            ui.onNodeWithTag("featured-current").assertTextEquals(draft)
            check(session.configValues[title] == draft)
        }
    }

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
        ui.onNodeWithText("Inspect feature flags").assertDoesNotExist()
    }

    private fun click(label: String) {
        ui.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}

private class FailFirstWrite : OverrideStorage {
    private var fail = true

    override suspend fun load(): Map<String, String> = emptyMap()

    override suspend fun set(
        key: String,
        value: String,
    ) {
        if (fail) {
            fail = false
            error("Disk full")
        }
    }

    override suspend fun remove(key: String) = Unit

    override suspend fun clear() = Unit
}
