package qa.reader

import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import qa.binary.BinaryFlags
import qa.binary.isExperimentEnabled

class DevelopmentTest {
    @Test
    fun bothBranchesOfTheTransitiveFlagAreTestable() {
        assertTrue(testConfigValues().isExperimentEnabled())
        for (value in listOf(false, true)) {
            val values = testConfigValues { set(BinaryFlags.experiment, value) }
            assertEquals(value, values.isExperimentEnabled())
        }
    }
}
