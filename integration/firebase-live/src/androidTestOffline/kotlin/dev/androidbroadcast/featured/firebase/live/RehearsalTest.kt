package dev.androidbroadcast.featured.firebase.live

import com.google.firebase.remoteconfig.internal.ConfigCacheClient
import com.google.firebase.remoteconfig.internal.ConfigContainer
import com.google.firebase.remoteconfig.internal.ConfigStorageClient
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.concurrent.Executor
import kotlin.test.Test

/** A new, disconnected installation cannot acquire a Firebase Installations token. */
internal class CacheOnly(
    private val adapter: FirebaseConfigValueProvider,
) : RemoteConfig by adapter {
    override suspend fun initialize() = adapter.reloadActive()
}

/** Only the network-disabled test APK can stage SDK cache entries and synthesize callbacks. */
internal class RehearsalTest {
    @Test
    fun rehearseWithoutBackend() {
        runProbe(online = false) {
            val storage = ConfigStorageClient.getInstance(context, "frc_${context.packageName}_firebase_fetch.json")
            val cache = ConfigCacheClient.getInstance(Executor { it.run() }, storage)

            suspend fun stage(version: Version) {
                cache
                    .put(
                        ConfigContainer
                            .newBuilder()
                            .replaceConfigsWith(version.parameters)
                            .withFetchTime(Date(version.ordinal * 1000L))
                            .build(),
                    ).await()
            }
            val updates = MutableSharedFlow<PendingUpdate>()
            val rehearsal =
                object : RemoteConfig by CacheOnly(FirebaseConfigValueProvider(sdk)) {
                    override val updates = updates

                    override suspend fun fetch(): UpdateResult {
                        stage(Version.A)
                        return UpdateResult.Success
                    }
                }
            exercise(rehearsal) { version ->
                report("REHEARSAL staging $version without Firebase servers")
                stage(version)
                val keys = if (version == Version.B) Version.A.parameters.keys else setOf(MARKER)
                updates.emit(PendingUpdate(keys))
            }
        }
    }
}
