package probe

import dev.androidbroadcast.featured.ConfigReader

/** The only checkout flag decision exported to other Kotlin modules. */
public fun ConfigReader.canUseExpressCheckout(): Boolean = isExpressEnabled()
