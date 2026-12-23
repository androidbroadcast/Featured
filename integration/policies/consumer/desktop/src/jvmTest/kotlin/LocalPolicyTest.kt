package probe.desktop

import kotlin.test.Test
import kotlin.test.assertTrue

class LocalPolicyTest {
    @Test
    fun testsUseTheLocalPolicy() {
        assertTrue(localFlag())
    }
}
