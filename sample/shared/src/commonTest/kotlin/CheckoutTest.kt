package dev.androidbroadcast.featured.sample

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.checkout.checkoutTitle
import dev.androidbroadcast.featured.sample.checkout.getFactor
import dev.androidbroadcast.featured.sample.checkout.getMaxItems
import dev.androidbroadcast.featured.sample.checkout.getTimeout
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

internal expect val expectedLimit: Int

internal class CheckoutTest {
    @Test
    fun readsGeneratedApiAcrossModules() =
        runTest {
            val app = Featured.create()
            val values = app.configValues
            assertEquals(20, CheckoutFlags.maxItems.defaultValue)
            assertEquals(expectedLimit, values.getMaxItems())
            assertFalse(values.isNewCheckoutEnabled())
            assertEquals(5000L, values.snapshot().getTimeout())
            assertEquals(1.25, values.getFactor())
            assertEquals("Pay", values.checkoutTitle())
            assertEquals(expectedLimit, values.snapshot(CheckoutFlags).maxItems)
            app.close()
        }
}
