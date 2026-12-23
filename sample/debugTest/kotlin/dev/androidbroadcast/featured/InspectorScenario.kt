package dev.androidbroadcast.featured

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement

/** Look up each key in the same open inspector, including rows initially outside the viewport. */
internal fun ComposeTestRule.exerciseInspector() {
    fun expect(text: String) {
        waitUntil(5000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(text).assertIsDisplayed()
    }

    fun click(text: String) {
        onNodeWithText(text).performClick()
    }

    fun find(key: String) {
        onNodeWithText("Search flags").performTextReplacement(key)
        onNodeWithTag("featured-flag:$key").assertIsDisplayed()
    }

    expect("Restricted preview")
    click("Inspect feature flags")
    for (key in listOf("checkout.limit", "checkout.timeout", "checkout.factor", "checkout.title")) {
        find(key)
        onNodeWithText("Edit override").assertIsDisplayed()
    }
    for (key in listOf("checkout.enabled", "checkout.restricted", "ui.compact", "promo.banner")) {
        find(key)
        onNodeWithContentDescription("Override $key").performClick()
        expect("${key != "checkout.restricted"} · Override")
    }
    click("Close inspector")
    expect("New checkout")
    expect("Standard access")
    expect("FEATURED   /   CHECKOUT")
    expect("Free shipping")

    click("Inspect feature flags")
    click("Reset all")
    expect("Reset 4 overrides?")
    click("Reset")
    find("checkout.restricted")
    expect("true · Default")
    click("Close inspector")
    expect("Classic checkout")
    expect("Restricted preview")
    expect("FEATURED   /   2.0")
    onNodeWithText("Free shipping").assertDoesNotExist()
}

/** Changing only provenance must not require a change to the numeric value. */
internal fun ComposeTestRule.exerciseEqualOverride(limit: Int) {
    fun expect(text: String) {
        waitUntil(5000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    fun open() {
        onNodeWithText("Inspect feature flags").performScrollTo().performClick()
        onNodeWithText("Search flags").performTextReplacement("checkout.limit")
    }

    expect("Limit: $limit")
    expect("DEFAULT · build default $limit")
    open()
    onNodeWithText("Edit override").performScrollTo().performClick()
    onNodeWithText("Override value").performTextReplacement(limit.toString())
    onNodeWithText("Save").performClick()
    expect("$limit · Override")
    onNodeWithText("Close inspector").performClick()
    expect("OVERRIDE · build default $limit")
    onNodeWithText("Freeze current limit").performScrollTo().performClick()
    expect("Snapshot: $limit · OVERRIDE")
    open()
    onNodeWithText("Reset override").performScrollTo().performClick()
    expect("$limit · Default")
    onNodeWithText("Close inspector").performClick()
    expect("DEFAULT · build default $limit")
    expect("Limit: $limit")
    expect("Snapshot: $limit · OVERRIDE")
}
