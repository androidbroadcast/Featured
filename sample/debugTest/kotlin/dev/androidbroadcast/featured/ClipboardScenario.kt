@file:Suppress("DEPRECATION")

package dev.androidbroadcast.featured

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

internal fun ComposeTestRule.exerciseReportCopy(display: (@Composable () -> Unit) -> Unit) {
    val copies = mutableListOf<String>()
    val clipboard =
        object : ClipboardManager {
            override fun getText(): AnnotatedString? = null

            override fun setText(annotatedString: AnnotatedString) {
                copies += annotatedString.text
                if (copies.size == 1) error("SENTINEL clipboard error")
            }
        }
    val remote =
        object : RemoteConfig {
            override val active = MutableStateFlow<RemoteValues>(activeValues(mapOf("title" to "SENTINEL candidate")))

            override suspend fun refresh(): UpdateResult = error("No commands")
        }
    val first = runBlocking { Featured.create { provider(remote) } }
    val next = runBlocking { Featured.create() }
    try {
        val session = mutableStateOf(first)
        display {
            CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                FeatureFlagsDebugScreen(session.value.configValues, mapOf("Checkout" to CheckoutFlags))
            }
        }
        onNodeWithTag("featured-list").performScrollToKey("flag:checkout.title")
        onNodeWithTag("featured-flag:checkout.title").performClick()
        onNodeWithText("Preview report").performScrollTo().performClick()
        val preview = onNodeWithTag("featured-copy-preview")
        val reviewed =
            preview
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        check("SENTINEL" !in reviewed && "REMOTE" in reviewed && "checkout.title" in reviewed)
        check(copies.isEmpty())
        remote.active.value = activeValues(emptyMap())
        waitForIdle()
        preview.assertTextEquals(reviewed)
        onNodeWithText("Copy").performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithText("Clipboard unavailable. Try again.").assertExists()
        check(onAllNodesWithText("SENTINEL clipboard error").fetchSemanticsNodes().isEmpty())
        onNodeWithText("Copy").performSemanticsAction(SemanticsActions.OnClick)
        preview.assertDoesNotExist()
        check(copies == listOf(reviewed, reviewed))
        onNodeWithText("Preview report").performSemanticsAction(SemanticsActions.OnClick)
        preview.assertExists()
        runOnIdle { session.value = next }
        preview.assertDoesNotExist()
        check(copies.size == 2)
    } finally {
        first.close()
        next.close()
    }
}
