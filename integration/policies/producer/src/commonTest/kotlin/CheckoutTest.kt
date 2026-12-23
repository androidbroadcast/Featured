package probe

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckoutTest {
    @Test
    fun bothDecisionsAreAvailableBeforeTheApplicationIsLinked() =
        runBlocking {
            assertEquals("FT_EXPRESS_8392/FT_GIFT_1945", selection(true))
            assertEquals("FT_STANDARD_6321/FT_REGULAR_2076", selection(false))
        }
}
