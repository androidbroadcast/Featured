package qa.reader

import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import qa.binary.BinaryFlags
import qa.binary.isExperimentEnabled

class LockedTest {
    @Test
    fun aForcedProfileStillRejectsSeeds() {
        assertTrue(testConfigValues().isExperimentEnabled())
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                testConfigValues { set(BinaryFlags.experiment, false) }
            }
        assertTrue(error.message.orEmpty().contains("Cannot change forced parameter 'binary.experiment'"))
    }
}
