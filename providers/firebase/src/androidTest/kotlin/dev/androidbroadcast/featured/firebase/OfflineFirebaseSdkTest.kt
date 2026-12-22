@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.firebase

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.internal.ConfigCacheClient
import com.google.firebase.remoteconfig.internal.ConfigContainer
import com.google.firebase.remoteconfig.internal.ConfigStorageClient
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Only this test knows the SDK's cache layout. No network, server, credentials or google-services.json. */
internal class OfflineFirebaseSdkTest {
    @Test
    fun activatePreparedCachesWithTheAndroidSdk() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.INTERNET))
            val id = context.packageName
            val options = FirebaseOptions.Builder().setApplicationId(id).build()
            val firebase = FirebaseApp.initializeApp(context, options, "featured-local")
            try {
                val sdk = FirebaseRemoteConfig.getInstance(firebase)
                sdk.reset().await()
                sdk.setDefaultsAsync(mapOf("size" to 99L)).await()
                val adapter = FirebaseConfigValueProvider(sdk)
                val limit = generatedParam("limit", 20, 40, "size")
                val enabled = generatedParam("enabled", true, remote = "checkout_enabled", policy = Policy.RemoteRequired)
                val timeout = generatedParam("timeout", 5000L, remote = "timeout")
                val title = generatedParam("title", "Pay", remote = "title")

                // Feed the real SDK's fetched cache instead of contacting Firebase Installations or Remote Config.
                val disk = ConfigStorageClient.getInstance(context, "frc_${id}_firebase_fetch.json")
                val cache = ConfigCacheClient.getInstance(Executor { it.run() }, disk)

                suspend fun stage(
                    version: String,
                    time: Long,
                ) {
                    val json =
                        context.assets
                            .open("Featured-RemoteConfig-$version.json")
                            .bufferedReader()
                            .use { it.readText() }
                    val data = JSONObject(json).getJSONObject("parameters")
                    val entries =
                        data.keys().asSequence().associateWith {
                            data.getJSONObject(it).getJSONObject("defaultValue").getString("value")
                        }
                    cache
                        .put(
                            ConfigContainer
                                .newBuilder()
                                .replaceConfigsWith(entries)
                                .withFetchTime(Date(time))
                                .build(),
                        ).await()
                }

                Featured.create { provider(adapter) }.use { session ->
                    val values = session.configValues
                    adapter.reloadActive()
                    assertEquals(FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT, sdk.getValue("size").source)
                    assertEquals(40, values[limit])
                    stage("A", 1000)
                    assertEquals(40, values[limit])
                    assertEquals(UpdateResult.Success, session.activate())
                    assertEquals(FirebaseRemoteConfig.VALUE_SOURCE_REMOTE, sdk.getValue("size").source)
                    assertEquals(42, values[limit])
                    assertTrue(values[enabled])
                    val frozen = values.snapshot()
                    stage("B", 2000)
                    assertEquals(42, values[limit])
                    assertEquals(UpdateResult.Success, session.activate())
                    assertEquals(FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT, sdk.getValue("size").source)
                    assertEquals(40, values[limit])
                    assertEquals(Source.DEFAULT, values.inspect(limit).source)
                    assertFalse(values[enabled])
                    assertEquals(0L, values[timeout])
                    assertEquals("", values[title])
                    assertEquals(42, frozen[limit])
                    assertEquals(UpdateResult.NoChanges, session.activate())
                    stage("A", 3000)
                    assertTrue(sdk.activate().await())
                    assertEquals(40, values[limit])
                    adapter.reloadActive()
                    assertEquals(42, values[limit])

                    // Enter activate() before cancelling. The real task may win the race.
                    // In either order the SDK version must arrive without another reload.
                    stage("B", 4000)
                    val activation = async(start = CoroutineStart.UNDISPATCHED) { session.activate() }
                    activation.cancelAndJoin()
                    if (!activation.isCancelled) assertEquals(UpdateResult.Success, activation.await())
                    val published = withTimeout(10_000) { adapter.active.first { it["size"] == null } }
                    assertEquals("0", published["timeout"])
                    assertEquals("", published["title"])
                    assertEquals(FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT, sdk.getValue("size").source)
                    assertEquals(40, values[limit])
                    assertEquals(42, frozen[limit])
                }
                sdk.reset().await()
                Unit
            } finally {
                firebase.delete()
            }
        }
}
