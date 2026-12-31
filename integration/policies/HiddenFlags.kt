package probe.app

import dev.androidbroadcast.featured.ConfigReader
import probe.CheckoutFlags
import probe.isExpressEnabled
import probe.isGiftEnabled

// Negative Kotlin compilation fixture for an unrelated consumer of the published AAR.
internal fun hidden(reader: ConfigReader): Boolean {
    println(CheckoutFlags.express)
    println(CheckoutFlags.gift)
    return reader.isExpressEnabled() || reader.isGiftEnabled()
}
