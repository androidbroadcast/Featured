package probe.bridge

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class BridgeTest {
    @Test
    fun testsOfTheIntermediateLibraryCanUseADynamicPrebuiltDependency() =
        runBlocking {
            assertEquals("FT_STANDARD_6321/FT_GIFT_1945", selection(true))
            assertEquals("FT_STANDARD_6321/FT_REGULAR_2076", selection(false))
        }
}
