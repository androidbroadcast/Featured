@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.sample

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.FeaturedConstant
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import dev.androidbroadcast.featured.sample.checkout.isRestrictedEnabled

// Exercise the optional alpha IR optimization without fixing a product flag in a library.
@FeaturedConstant("false")
private fun ConfigReader.testFixed(): Boolean = false

internal fun fixedProbe(reader: () -> ConfigReader): Boolean = reader().testFixed()

internal fun applicationProbe(reader: ConfigReader): Boolean = reader.isRestrictedEnabled()

internal fun dynamicProbe(reader: ConfigReader): Boolean = reader.isNewCheckoutEnabled()
