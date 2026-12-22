@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.firebase

import com.google.android.gms.tasks.Tasks
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.ConfigUpdateListenerRegistration
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigInfo
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.generatedParam
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class FirebaseConfigValueProviderTest {
    private val sdk = mockk<FirebaseRemoteConfig>()
    private val adapter = FirebaseConfigValueProvider(sdk)

    private fun candidate(
        value: String,
        origin: Int = FirebaseRemoteConfig.VALUE_SOURCE_REMOTE,
    ): FirebaseRemoteConfigValue {
        val result = mockk<FirebaseRemoteConfigValue>()
        every { result.source } returns origin
        every { result.asString() } returns value
        return result
    }

    private fun template(id: String): Map<String, FirebaseRemoteConfigValue> {
        val text = java.io.File(System.getProperty("featured.fixtures"), "Featured-RemoteConfig-$id.json").readText()
        return Json.parseToJsonElement(text).jsonObject.getValue("parameters").jsonObject.mapValues {
            candidate(
                it.value.jsonObject
                    .getValue("defaultValue")
                    .jsonObject
                    .getValue("value")
                    .jsonPrimitive.content,
            )
        }
    }

    @Test
    fun templatesAreActivatedAtomically() =
        runTest {
            val a = template("A")
            val b = template("B")
            val limit = generatedParam("limit", 20, 40, "size")
            val enabled = generatedParam("enabled", true, remote = "checkout_enabled", policy = Policy.RemoteRequired)
            val timeout = generatedParam("timeout", 5000L, remote = "timeout")
            val title = generatedParam("title", "Pay", remote = "title")
            every { sdk.ensureInitialized() } returns Tasks.forResult(mockk<FirebaseRemoteConfigInfo>())
            every { sdk.all } returns
                mapOf(
                    "size" to candidate("99", FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT),
                    "checkout_enabled" to candidate("true", FirebaseRemoteConfig.VALUE_SOURCE_STATIC),
                )
            every { sdk.fetch() } returns Tasks.forResult<Void>(null)
            every { sdk.activate() } returns Tasks.forResult(true)
            val app = Featured.create { provider(adapter) }
            val values = app.configValues
            assertEquals(40, values[limit])
            assertFalse(values[enabled])
            verify(exactly = 0) { sdk.fetch() }
            every { sdk.all } returns a
            assertEquals(UpdateResult.Success, app.refresh())
            val frozen = values.snapshot()
            assertTrue(values[enabled])
            assertEquals(42, values[limit])
            assertEquals(9000000000L, values[timeout])
            every { sdk.all } returns b
            assertEquals(UpdateResult.Success, app.fetch())
            assertEquals(42, values[limit])
            assertEquals(UpdateResult.Success, app.activate())
            assertEquals(40, values[limit])
            assertFalse(values[enabled])
            assertEquals("", values[title])
            assertEquals(0L, values[timeout])
            assertEquals(42, frozen[limit])
            every { sdk.activate() } returns Tasks.forResult(false)
            assertEquals(UpdateResult.NoChanges, app.activate())
            every { sdk.all } returns a
            adapter.reloadActive()
            val failure = IllegalStateException("offline")
            every { sdk.fetch() } returns Tasks.forException(failure)
            assertEquals(UpdateResult.Failure(failure), app.refresh())
            assertEquals(42, values[limit])
            verify(exactly = 5) { sdk.all }
            app.close()
        }

    @Test
    fun realtimeListenerDoesNotActivateAndIsRemoved() =
        runTest {
            val listener = slot<ConfigUpdateListener>()
            val registration = mockk<ConfigUpdateListenerRegistration>(relaxed = true)
            every { sdk.addOnConfigUpdateListener(capture(listener)) } returns registration
            val event = async { adapter.updates.first() }
            testScheduler.runCurrent()
            val change = mockk<ConfigUpdate>()
            every { change.updatedKeys } returns setOf("size")
            listener.captured.onUpdate(change)
            assertEquals(setOf("size"), event.await().keys)
            val error = async { assertFailsWith<FirebaseRemoteConfigException> { adapter.updates.first() } }
            testScheduler.runCurrent()
            listener.captured.onError(mockk<FirebaseRemoteConfigException>(relaxed = true))
            error.await()
            verify(exactly = 2) { registration.remove() }
            verify(exactly = 0) { sdk.activate() }
        }
}
