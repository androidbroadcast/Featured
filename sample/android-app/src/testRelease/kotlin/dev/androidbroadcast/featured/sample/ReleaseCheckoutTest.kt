package dev.androidbroadcast.featured.sample

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.androidbroadcast.featured.exerciseRelease
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h920dp-xhdpi")
class ReleaseCheckoutTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun onlyTheRolloutStaysDynamic() {
        ui.exerciseRelease(initialLimit = 30)
    }
}
