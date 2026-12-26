package dev.androidbroadcast.featured.sample

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.checkout.checkoutTitle
import dev.androidbroadcast.featured.sample.checkout.getFactor
import dev.androidbroadcast.featured.sample.checkout.getMaxItems
import dev.androidbroadcast.featured.sample.checkout.getTimeout
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal expect val expectedLimit: Int

internal class CheckoutTest {
    @Test
    fun sameFlagGetterReadsLiveAndCapturedFrames() =
        runTest {
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow(activeValues(mapOf("checkout_enabled" to "true")))

                    override suspend fun refresh(): UpdateResult {
                        active.value = activeValues(emptyMap())
                        return UpdateResult.Success
                    }
                }
            val app = Featured.create { provider(remote) }
            val live = app.configValues
            val all = live.snapshot()
            val group = live.snapshot(CheckoutFlags)
            assertTrue(live.isNewCheckoutEnabled())
            app.refresh()
            assertFalse(live.isNewCheckoutEnabled())
            assertFalse(live.snapshot(CheckoutFlags).isNewCheckoutEnabled())
            app.close()
            assertTrue(group.isNewCheckoutEnabled())
            assertTrue(all.isNewCheckoutEnabled())
        }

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
