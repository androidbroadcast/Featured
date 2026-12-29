package dev.androidbroadcast.featured

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.inspector.InspectorHost
import dev.androidbroadcast.featured.inspector.ReportPolicy
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.promotions.PromotionsFlags
import kotlinx.coroutines.runBlocking

// Both Android and Desktop must export the same bytes and understand the other host's payload.
private const val PAYLOAD =
    """[1,[["checkout.factor","Double","-0.5"],["checkout.limit","Int","0"],""" +
        """["checkout.timeout","Long","-9223372036854775808"],["checkout.title","String",""],["promo.banner","Boolean","false"]]]"""

internal fun ComposeTestRule.exercisePresetExchange(
    path: String,
    display: (@Composable () -> Unit) -> Unit,
) {
    fun press(label: String) {
        onNodeWithText(label).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    fun expect(text: String) {
        waitUntil(5000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    val store = FeaturedOverrides(FileOverrideStorage(path))
    val session = runBlocking { Featured.create { overrides(store) } }
    val peer = runBlocking { Featured.create { overrides(store) } }
    try {
        val safe = setOf("checkout.factor", "checkout.limit", "checkout.timeout", "checkout.title", "promo.banner")
        val host = InspectorHost(session, reports = ReportPolicy(allowValues = safe), incomingPreset = PAYLOAD)
        val groups = mapOf("Checkout" to CheckoutFlags, "Promotions" to PromotionsFlags)
        display {
            FeatureFlagsDebugScreen(session.configValues, groups, host)
        }
        val values = peer.configValues
        onNodeWithText("Search flags").performTextReplacement("promo.banner")
        press("Tools")
        press("Presets")
        press("Review from host")
        expect("Apply 5 overrides?")
        expect("4 hidden by filters. Unrelated overrides are preserved.")
        press("Cancel")
        check(values.inspect(CheckoutFlags.timeout).source == Source.DEFAULT)
        press("Review from host")
        press("Apply")
        expect("false · Override")
        check(values[CheckoutFlags.timeout] == Long.MIN_VALUE)
        check(values[CheckoutFlags.factor] == -0.5)
        check(values[CheckoutFlags.maxItems] == 0)
        check(values[CheckoutFlags.title].isEmpty())
        press("Tools")
        press("Presets")
        press("Review export")
        onNodeWithTag("featured-copy-preview").assertTextEquals(PAYLOAD)
        press("Cancel")
        press("Filters")
        press("Reset Checkout · 4")
        expect("Reset Checkout · 4 overrides?")
        expect("4 hidden by filters. Unrelated overrides are preserved.")
        press("Reset")
        waitUntil(5000) { values.inspect(CheckoutFlags.timeout).source == Source.DEFAULT }
        expect("false · Override")
        press("Undo")
        waitUntil(5000) { values[CheckoutFlags.timeout] == Long.MIN_VALUE }
        check(values[CheckoutFlags.title].isEmpty())
        expect("false · Override")
    } finally {
        peer.close()
        session.close()
    }
}
