package dev.androidbroadcast.featured

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
        onNodeWithTag("featured-edit:$key").assertIsDisplayed()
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
    onNodeWithTag("featured-edit:checkout.limit").performScrollTo().performClick()
    onNodeWithText("Override value").performTextReplacement(limit.toString())
    onNodeWithText("Save").performClick()
    expect("$limit · Override")
    onNodeWithText("Close inspector").performClick()
    expect("OVERRIDE · build default $limit")
    onNodeWithText("Freeze current limit").performScrollTo().performClick()
    expect("Snapshot: $limit · OVERRIDE")
    open()
    onNodeWithTag("featured-flag:checkout.limit").performClick()
    onNodeWithText("Reset override").assertIsDisplayed().performClick()
    onNodeWithContentDescription("Close details").performClick()
    expect("$limit · Default")
    onNodeWithText("Close inspector").performClick()
    expect("DEFAULT · build default $limit")
    expect("Limit: $limit")
    expect("Snapshot: $limit · OVERRIDE")
}

/** Search reveals collapsed groups. The original sections return when the search is cleared. */
internal fun ComposeTestRule.exerciseFlagDetails(limit: Int) {
    fun displayed(text: String) {
        onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    onNodeWithText("Inspect feature flags").performScrollTo().performClick()
    val group = onNodeWithTag("featured-group:CheckoutFlags")
    val row = onNodeWithTag("featured-flag:checkout.limit")
    group.performClick()
    row.assertDoesNotExist()
    val search = onNodeWithText("Search flags")
    search.performTextReplacement(" INT   getMaxItems ")
    row.assertIsDisplayed()
    onNodeWithText("Build default").assertDoesNotExist()
    onNodeWithText("size").assertDoesNotExist()
    row.performClick()
    onNodeWithTag("featured-current").assertTextEquals(limit.toString())
    for (field in listOf("Int", "Standard", "Build default", "Base default", "20", "size", "Missing", "getMaxItems()")) {
        displayed(field)
    }
    displayed("maxItems")
    displayed("dev.androidbroadcast.featured.sample.checkout")
    onNodeWithContentDescription("Close details").performClick()
    onNodeWithContentDescription("Clear search").performClick()
    row.assertDoesNotExist()
    group.performClick()
    row.assertIsDisplayed()

    onNodeWithTag("featured-features").performClick()
    onNodeWithTag("featured-feature:PromotionsFlags").performClick()
    group.assertDoesNotExist()
    onNodeWithTag("featured-flag:promo.banner").performClick()
    displayed("Free shipping banner")
    displayed("Boolean")
    displayed("promo")
    onNodeWithText("Edit override").performClick()
    onNodeWithText("Save").performClick()
    waitUntil(5000) { onAllNodesWithText("Override").fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag("featured-current").assertTextEquals("false")
    onNodeWithText("Reset override").performClick()
    waitUntil(5000) { onAllNodesWithText("Default").fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription("Close details").performClick()
    search.performTextReplacement("checkout")
    onNodeWithText("Clear filters").performClick()
    row.assertIsDisplayed()
}
