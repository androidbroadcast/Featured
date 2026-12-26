package qa.shared

import dev.androidbroadcast.featured.testing.testConfigValues
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedTest {
    @Test fun simulatorValue() {
        assertEquals(4, testConfigValues().getTargetNumber())
    }
}
