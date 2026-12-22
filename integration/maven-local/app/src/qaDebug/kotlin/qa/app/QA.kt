package qa.app

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride

suspend fun checkOverride(store: FeaturedOverrides) {
    val app = Featured.create { overrides(store) }
    val values = app.configValues
    values.override(AppFlags.maxItems, 6)
    check(values.getMaxItems() == 6)
    values.resetOverride(AppFlags.maxItems)
    check(values.getMaxItems() == 40)
    app.close()
}
