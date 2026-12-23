package dev.androidbroadcast.featured

import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test

class DistributionTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun onlyTheRolloutStaysDynamic() {
        ui.setContent { SampleApp() }
        ui.exerciseRelease(initialLimit = 40)
    }
}
