package dev.androidbroadcast.featured.sample.promotions

import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.generated.GeneratedRemoteFlagsSampleFeaturePromotions
import dev.androidbroadcast.featured.testing.fakeConfigValues
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PromotionsRemoteTest {
    @Test
    fun seededRemoteFlagDrivesTheBanner() =
        runTest {
            val promo = GeneratedRemoteFlagsSampleFeaturePromotions.promoBannerEnabled
            val values = fakeConfigValues { set(promo, true) }
            val expected = ConfigValue(true, ConfigValue.Source.REMOTE)
            assertEquals(expected, values.getValue(promo))
            assertEquals(expected, values.observe(promo).first())
            assertEquals(true, values.promoBannerEnabledFlow().first())
        }
}
