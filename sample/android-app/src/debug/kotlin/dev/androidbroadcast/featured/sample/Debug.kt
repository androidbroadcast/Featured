package dev.androidbroadcast.featured.sample

import androidx.activity.compose.setContent
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.DebugSampleApp
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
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
        DebugSampleApp(
            storage,
            supplied,
            inspectorProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) { enabled, limit ->
            if (supplied != null) DebugGraph.firstFrame.compareAndSet(null, enabled to limit)
        }
    }
}
