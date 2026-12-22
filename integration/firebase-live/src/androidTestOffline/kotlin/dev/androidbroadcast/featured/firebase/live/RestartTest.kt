package dev.androidbroadcast.featured.firebase.live

import dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider
import kotlin.test.Test

internal class RestartTest {
    @Test
    fun readActivatedCacheInFreshProcess() {
        runProbe(online = false, restart = true) {
            // The live path uses the unmodified adapter with its persisted installation.
            val adapter = FirebaseConfigValueProvider(sdk)
            openSession(if (live) adapter else CacheOnly(adapter)).use { session ->
                report("restart C " + Version.C.verify(session.configValues, sdk))
            }
        }
    }
}
