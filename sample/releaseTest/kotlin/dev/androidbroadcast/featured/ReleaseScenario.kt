package dev.androidbroadcast.featured

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

/** The two demo responses try to enable new checkout and compact header respectively. */
internal fun ComposeTestRule.exerciseRelease(initialLimit: Int) {
    fun expect(text: String) {
        waitUntil(5000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    fun expectFixedFlags() {
        expect("Classic checkout")
        expect("Standard access")
        expect("FEATURED   /   2.0")
        onNodeWithText("Inspect feature flags").assertDoesNotExist()
        onNodeWithText("New checkout").assertDoesNotExist()
        onNodeWithText("Restricted preview").assertDoesNotExist()
        onNodeWithText("FEATURED   /   CHECKOUT").assertDoesNotExist()
    }

    expect("Limit: $initialLimit")
    expectFixedFlags()
    onNodeWithText("Free shipping").assertDoesNotExist()
    onNodeWithText("Refresh").performScrollTo().performClick()
    expect("Limit: 42")
    expect("Free shipping")
    expectFixedFlags()
    onNodeWithText("Refresh").performScrollTo().performClick()
    expect("Limit: $initialLimit")
    expectFixedFlags()
    onNodeWithText("Free shipping").assertDoesNotExist()
}
