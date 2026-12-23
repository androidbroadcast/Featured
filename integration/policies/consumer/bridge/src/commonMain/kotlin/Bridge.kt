package probe.bridge

import dev.androidbroadcast.featured.Featured

public suspend fun selection(enabled: Boolean): String {
    Featured.create().use { check(it.configValues.isBridgeEnabled()) }
    return probe.selection(enabled)
}
