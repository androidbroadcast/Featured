package qa.shared

import dev.androidbroadcast.featured.testing.testConfigValues
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharedProfileTest {
    @Test
    fun testCatalogAppliesToTheProducersOwnFlags() {
        for (enabled in listOf(false, true)) {
            val values = testConfigValues { set(SharedFlags.experiment, enabled) }
            assertEquals(enabled, values.isExperimentEnabled())
        }
        assertTrue(testConfigValues().isExperimentEnabled())
    }
}
