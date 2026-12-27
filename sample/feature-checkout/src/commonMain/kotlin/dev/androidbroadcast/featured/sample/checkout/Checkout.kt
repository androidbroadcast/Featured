package dev.androidbroadcast.featured.sample.checkout

import dev.androidbroadcast.featured.ConfigReader

public fun ConfigReader.checkoutHeading(): String = if (isNewCheckoutEnabled()) "New checkout" else "Classic checkout"

public fun ConfigReader.checkoutAccess(): String = if (isRestrictedEnabled()) "Restricted preview" else "Standard access"
