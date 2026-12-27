package example.checkout

import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutTest {
    @Test
    fun readsDebugConfiguration() {
        val values = testConfigValues { set(CheckoutFlags.newCheckout, true) }
        assertTrue(values.isNewCheckoutEnabled())
        assertFalse(testConfigValues().isNewCheckoutEnabled())
        assertEquals(40, values.getMaxItems())
        assertEquals(20, CheckoutFlags.maxItems.defaultValue)
        assertEquals(values[CheckoutFlags.maxItems], values.getMaxItems())
    }

    @Test
    fun readsDebugRestrictedDefaultWithoutOverride() {
        assertTrue(testConfigValues().isRestrictedEnabled())
        assertFalse(testConfigValues { set(CheckoutFlags.restricted, false) }.isRestrictedEnabled())
    }
}
