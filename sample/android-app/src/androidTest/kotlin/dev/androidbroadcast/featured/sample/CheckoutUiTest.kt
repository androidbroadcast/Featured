package dev.androidbroadcast.featured.sample

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PowerManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.testing.junit4.FeaturedRule
import dev.androidbroadcast.featured.testing.junit4.TestEnvironment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val environment =
    TestEnvironment { session ->
        DebugGraph.firstFrame.set(null)
        val previous = DebugGraph.session.getAndSet(session)
        AutoCloseable { DebugGraph.session.set(previous) }
    }

class CheckoutUiTest {
    @get:Rule(order = 0)
    val flags =
        FeaturedRule(environment) {
            set(CheckoutFlags.newCheckout, true)
            remote { put("size", "20") }
        }

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun firstFrameAndSessionUpdates() {
        ui.onNodeWithTag("new-checkout").performScrollTo().assertIsDisplayed()
        assertEquals(true to 20, DebugGraph.firstFrame.get())
        assertEquals(0, flags.remote.refreshCount + flags.remote.fetchCount)
        runBlocking { flags.set(CheckoutFlags.maxItems, 6) }
        awaitLimit(6)
        runBlocking {
            flags.reset(CheckoutFlags.maxItems)
            flags.reset(CheckoutFlags.newCheckout)
        }
        awaitLimit(20)
        ui.waitUntil(5000) { ui.onAllNodesWithTag("classic-checkout").fetchSemanticsNodes().isNotEmpty() }
        flags.remote.respondWith(mapOf("size" to "42", "checkout_enabled" to "true"))
        ui.onNodeWithTag("limit").assertTextEquals("Limit: 20")
        ui
            .onNodeWithTag("refresh")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        awaitLimit(42)
        ui.onNodeWithTag("new-checkout").performScrollTo().assertIsDisplayed()
        assertEquals(1, flags.remote.refreshCount)
        ui.activityRule.scenario.recreate()
        awaitLimit(42)
        assertEquals(1, flags.remote.refreshCount)
    }

    @Test
    fun inspectorUsesTheWholeWindowButKeepsControlsClearOfSystemBars() {
        ui.onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        val window = ui.onNodeWithTag("inspector-window").fetchSemanticsNode().boundsInWindow
        val close = ui.onNodeWithText("Close inspector").fetchSemanticsNode().boundsInWindow
        ui.onNodeWithTag("featured-list").performScrollToKey("flag:ui.compact")
        val last =
            ui
                .onNodeWithTag("featured-flag:ui.compact")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInWindow
        ui.runOnIdle {
            val decor = ui.activity.window.decorView
            val safe =
                checkNotNull(ViewCompat.getRootWindowInsets(decor))
                    .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            assertEquals(decor.width, window.width.toInt())
            assertEquals(decor.height, window.height.toInt())
            assertTrue(close.top >= safe.top && close.left >= safe.left)
            assertTrue(last.bottom <= decor.height - safe.bottom && last.right <= decor.width - safe.right)
        }
    }

    @Test
    fun providerLabRecoversWithoutChangingTheInstalledAccount() {
        ui.onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        ui.onNodeWithText("Offline lab").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Tools").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Search flags").performTextReplacement("checkout.limit")
        for ((outcome, limit) in listOf("Failure" to 42, "Success" to 70)) {
            ui.onNodeWithText("42 · Remote").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Tools").performClick()
            ui.onNodeWithText("Provider").performClick()
            if (outcome == "Failure") ui.onNodeWithText("None observed").assertExists()
            ui.onNodeWithTag("featured-command-Refresh").performScrollTo().performClick()
            ui.waitUntil(10000) {
                ui.onAllNodesWithText("Refresh · $outcome", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("Done").performClick()
            ui.onNodeWithText("$limit · Remote").performScrollTo().assertIsDisplayed()
        }
        ui.onNodeWithText("Exit simulation").performClick()
        ui.onNodeWithText("Close inspector").performClick()
        awaitLimit(20)
        assertEquals(0, flags.remote.refreshCount + flags.remote.fetchCount + flags.remote.activateCount)
    }

    @Test
    fun clipboardContainsOnlyTheReviewedFlagReport() {
        awaitClipboardWindow()
        val clipboard = checkNotNull(ui.activity.getSystemService(ClipboardManager::class.java))
        // A previous run's identical report must never satisfy the copy assertion.
        clipboard.setPrimaryClip(ClipData.newPlainText("test", "Waiting for a new report"))
        ui.onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        ui.onNodeWithTag("featured-list").performScrollToKey("flag:checkout.title")
        ui.onNodeWithTag("featured-flag:checkout.title").performScrollTo().performClick()
        ui.onNodeWithText("Preview report").performScrollTo().performClick()
        val preview =
            ui
                .onNodeWithTag("featured-copy-preview")
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        assertTrue("checkout.title" in preview && "Values redacted" in preview && "Pay" !in preview)
        ui.onNodeWithText("Copy").performClick()
        ui.onNodeWithTag("featured-copy-preview").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close details").performClick()
        ui.onNodeWithText("Close inspector").performClick()
        awaitClipboardWindow()
        // Inspect the first available clip even if its contents are wrong.
        var copied: ClipData? = null
        ui.waitUntil("Readable clip in the focused activity", 5_000) {
            copied = clipboard.primaryClip
            copied != null
        }
        val report = checkNotNull(copied)
        assertEquals(1, report.itemCount)
        assertEquals(preview, report.getItemAt(0).text.toString())
        assertEquals(0, flags.remote.refreshCount + flags.remote.fetchCount + flags.remote.activateCount)
    }

    @Test
    fun inspectorIncludesAllFeatureModulesAndTracksSourceChanges() {
        ui.onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        val search = ui.onNodeWithText("Search flags")
        search.performTextInput("promo.banner")
        ui.onNodeWithTag("featured-flag:promo.banner").performScrollTo().assertIsDisplayed()
        search.performTextReplacement("ui.compact")
        ui.onNodeWithTag("featured-flag:ui.compact").performScrollTo().assertIsDisplayed()
        search.performTextReplacement("size")
        ui.onNodeWithTag("featured-flag:checkout.limit").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("20 · Remote").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("featured-flag:checkout.limit").performClick()
        ui.onNodeWithText("Present").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("getMaxItems()").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Edit override").assertDoesNotExist()
        runBlocking { flags.set(CheckoutFlags.maxItems, 20) }
        ui.waitUntil(5000) { ui.onAllNodesWithText("Override").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Not evaluated").assertExists()
        ui.onNodeWithContentDescription("Close details").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("20 · Override").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Close inspector").performClick()
        ui.onNodeWithTag("limit").assertTextEquals("Limit: 20")
        awaitSource("OVERRIDE")
        runBlocking { flags.reset(CheckoutFlags.maxItems) }
        awaitSource("REMOTE")
        ui.onNodeWithTag("limit").assertTextEquals("Limit: 20")
        assertEquals(0, flags.remote.refreshCount + flags.remote.fetchCount)
    }

    private fun awaitClipboardWindow() {
        // Android restricts clipboard reads to a focused app on an unlocked display.
        val activity = ui.activity
        val power = checkNotNull(activity.getSystemService(PowerManager::class.java))
        val keyguard = checkNotNull(activity.getSystemService(KeyguardManager::class.java))
        ui.waitUntil("Awake, unlocked display and focused checkout activity", 5_000) {
            power.isInteractive && !keyguard.isKeyguardLocked && ui.runOnUiThread { activity.hasWindowFocus() }
        }
    }

    private fun awaitSource(source: String) {
        val label = "$source · build default 30"
        ui.waitUntil(5000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }

    private fun awaitLimit(limit: Int) {
        ui.waitUntil(5000) { ui.onAllNodesWithText("Limit: $limit").fetchSemanticsNodes().isNotEmpty() }
    }
}
