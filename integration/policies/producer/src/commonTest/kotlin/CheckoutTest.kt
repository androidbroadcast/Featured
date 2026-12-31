package probe

import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckoutTest {
    @Test
    fun isolatedTestsUseTheBaseCatalogAndUnconfiguredDefault() =
        runBlocking {
            Featured.create().use { session ->
                check(!session.configValues.canUseExpressCheckout())
                check(!session.configValues.snapshot().canUseExpressCheckout())
            }
            assertEquals("FT_STANDARD_6321/FT_GIFT_1945", selection(true))
            assertEquals("FT_STANDARD_6321/FT_REGULAR_2076", selection(false))
        }
}
