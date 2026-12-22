package dev.androidbroadcast.featured.firebase.live

import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider
import kotlinx.coroutines.tasks.await
import kotlin.test.Test

internal class LiveTest {
    @Test
    fun fetchActivateAndListen() {
        runProbe(online = true) {
            sdk
                .setConfigSettingsAsync(
                    FirebaseRemoteConfigSettings
                        .Builder()
                        .setMinimumFetchIntervalInSeconds(0)
                        .setFetchTimeoutInSeconds(30)
                        .build(),
                ).await()
            exercise(FirebaseConfigValueProvider(sdk)) { version ->
                report("PUBLISH $version now in Firebase Console. Keep this app in foreground. Timeout 4 min.")
            }
        }
    }
}
