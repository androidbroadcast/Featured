package dev.androidbroadcast.featured.sample

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import dev.androidbroadcast.featured.sample.checkout.isRestrictedEnabled

internal fun fixedProbe(reader: () -> ConfigReader): Boolean = reader().isRestrictedEnabled()

internal fun dynamicProbe(reader: ConfigReader): Boolean = reader.isNewCheckoutEnabled()
