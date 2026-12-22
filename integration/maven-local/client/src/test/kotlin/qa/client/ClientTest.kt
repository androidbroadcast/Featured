package qa.client

import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertThrows
import org.junit.Test
import qa.shared.SharedFlags

class ClientTest {
    @Test fun forcedValueCannotBeSeeded() {
        assertThrows(IllegalArgumentException::class.java) {
            testConfigValues { set(SharedFlags.locked, true) }
        }
    }
}
