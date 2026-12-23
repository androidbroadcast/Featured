@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import kotlinx.coroutines.runBlocking

internal fun ComposeTestRule.exerciseReadOnlyInspector(
    path: String,
    display: (@Composable () -> Unit) -> Unit,
) {
    fun expect(text: String) {
        waitUntil(5000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    val store = FeaturedOverrides(FileOverrideStorage(path))
    val withStore = runBlocking { Featured.create { overrides(store) } }
    val withoutStore = runBlocking { Featured.create() }
    try {
        val session = mutableStateOf(withStore)
        val allowed = mutableStateOf(false)
        val groups = mapOf("Checkout" to CheckoutFlags)
        runBlocking { withStore.configValues.override(CheckoutFlags.maxItems, 37) }
        display {
            FeatureFlagsDebugScreen(session.value.configValues, groups, Modifier, allowOverrides = allowed.value)
        }
        expect("Read only. This profile disables overrides.")
        onNodeWithText("Search flags").performTextReplacement("checkout.limit")
        expect("37 · Override")
        for (button in listOf("Reset all", "Reset override", "Edit override")) {
            onNodeWithText(button).assertDoesNotExist()
        }
        onNodeWithText("Search flags").performTextReplacement("checkout.enabled")
        expect("checkout.enabled")
        onNodeWithContentDescription("Override checkout.enabled").assertDoesNotExist()

        // Changing permissions must also invalidate any pending confirmation.
        runOnIdle { allowed.value = true }
        expect("Reset all")
        onNodeWithText("Reset all").performClick()
        expect("Reset 1 override?")
        runOnIdle { allowed.value = false }
        expect("Read only. This profile disables overrides.")
        onNodeWithText("Reset 1 override?").assertDoesNotExist()
        check(withStore.configValues[CheckoutFlags.maxItems] == 37)

        runOnIdle {
            allowed.value = true
            session.value = withoutStore
        }
        expect("Read only. This session has no FeaturedOverrides store.")
        onNodeWithContentDescription("Override checkout.enabled").assertDoesNotExist()
        onNodeWithText("Reset all").assertDoesNotExist()
    } finally {
        withStore.close()
        withoutStore.close()
    }
}
