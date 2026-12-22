package dev.androidbroadcast.featured.sample

import androidx.activity.compose.setContent
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.SampleApp
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import java.util.concurrent.atomic.AtomicReference

object DebugGraph {
    val firstFrame = AtomicReference<Pair<Boolean, Int>?>()
    val session = AtomicReference<Featured?>()
    private var installation: FeaturedOverrides? = null

    @Synchronized fun storage(path: String): FeaturedOverrides =
        installation ?: FeaturedOverrides(
            FileOverrideStorage(path),
        ).also { installation = it }
}

internal fun MainActivity.renderSample() {
    val supplied = DebugGraph.session.get()
    val storage = DebugGraph.storage(filesDir.resolve("featured.flags").absolutePath)
    setContent {
        if (supplied != null) {
            SampleApp(supplied, onFrame = { enabled, limit -> DebugGraph.firstFrame.compareAndSet(null, enabled to limit) })
        } else {
            SampleApp(configure = { overrides(storage) }) { values, limit ->
                if (limit == null) {
                    values.resetOverride(CheckoutFlags.maxItems)
                } else {
                    values.override(CheckoutFlags.maxItems, limit)
                }
            }
        }
    }
}
