@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.firebase

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.ConfigUpdateListenerRegistration
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigInfo
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.generatedParam
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    private fun template(id: String): Map<String, FirebaseRemoteConfigValue> {
        val text = java.io.File(System.getProperty("featured.fixtures"), "Featured-RemoteConfig-$id.json").readText()
        return Json.parseToJsonElement(text).jsonObject.getValue("parameters").jsonObject.mapValues {
            firebaseCandidate(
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
                    "size" to firebaseCandidate("99", FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT),
                    "checkout_enabled" to firebaseCandidate("true", FirebaseRemoteConfig.VALUE_SOURCE_STATIC),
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
    fun cancellingAQueuedActivationDoesNotStartAnotherSdkTask() =
        runTest {
            val pending = TaskCompletionSource<Boolean>()
            every { sdk.activate() } returns pending.task
            every { sdk.all } returns mapOf("size" to firebaseCandidate("71"))
            val first = async(start = CoroutineStart.UNDISPATCHED) { adapter.activate() }
            val queued = async(start = CoroutineStart.UNDISPATCHED) { adapter.activate() }
            queued.cancelAndJoin()
            pending.setResult(true)
            assertEquals(UpdateResult.Success, first.await())
            assertFailsWith<CancellationException> { queued.await() }
            assertEquals("71", adapter.active.value["size"])
            verify(exactly = 1) { sdk.activate() }
            verify(exactly = 1) { sdk.all }
        }

    @Test
    fun sdkCancellationAndStartFailureReleasePublicationWithoutCapturing() =
        runTest {
            val failure = IllegalArgumentException("cannot start")
            every { sdk.activate() } returns Tasks.forCanceled<Boolean>() andThenThrows failure andThen Tasks.forResult(false)
            every { sdk.all } returns mapOf("size" to firebaseCandidate("42"))
            assertFailsWith<CancellationException> { adapter.activate() }
            assertEquals(failure, assertFailsWith<IllegalArgumentException> { adapter.activate() })
            assertEquals(UpdateResult.NoChanges, adapter.activate())
            assertEquals("42", adapter.active.value["size"])
            verify(exactly = 1) { sdk.all }
        }

    @Test
    fun overflowInvalidatesOnceAndClosingOneSessionKeepsTheOtherListener() =
        runTest {
            val listeners = mutableListOf<ConfigUpdateListener>()
            val left = mockk<ConfigUpdateListenerRegistration>(relaxed = true)
            val right = mockk<ConfigUpdateListenerRegistration>(relaxed = true)
            every { sdk.addOnConfigUpdateListener(capture(listeners)) } returnsMany listOf(left, right)
            every { sdk.ensureInitialized() } returns Tasks.forResult(mockk<FirebaseRemoteConfigInfo>())
            every { sdk.all } returns emptyMap()
            val a = Featured.create { provider(adapter) }
            val b = Featured.create { provider(adapter) }
            val received = mutableListOf<PendingUpdate>()
            val first = launch { a.updates.collect { error("Unrelated listener received an event") } }
            testScheduler.runCurrent()
            val second = launch { b.updates.collect { received += it } }
            testScheduler.runCurrent()
            a.close()
            first.join()
            verify(exactly = 1) { left.remove() }
            verify(exactly = 0) { right.remove() }
            val change = mockk<ConfigUpdate>()
            every { change.updatedKeys } returns (1..256).map { "k$it" }.toSet()
            listeners.last().onUpdate(change)
            every { change.updatedKeys } returns setOf("extra")
            listeners.last().onUpdate(change)
            listeners.last().onUpdate(change)
            testScheduler.runCurrent()
            assertEquals(listOf(PendingUpdate(null)), received)
            listeners.last().onUpdate(change)
            testScheduler.runCurrent()
            assertEquals(PendingUpdate(setOf("extra")), received.last())
            b.close()
            second.join()
            verify(exactly = 1) { right.remove() }
            verify(exactly = 0) { sdk.fetch() }
            verify(exactly = 0) { sdk.activate() }
        }

    @Test
    fun fullBatchSurvivesDuplicatesAndDrainsBeforeTheListenerError() =
        runTest {
            val listener = slot<ConfigUpdateListener>()
            val registration = mockk<ConfigUpdateListenerRegistration>(relaxed = true)
            every { sdk.addOnConfigUpdateListener(capture(listener)) } returns registration
            val received = mutableListOf<PendingUpdate>()
            val failure = mockk<FirebaseRemoteConfigException>(relaxed = true)
            val collector =
                async {
                    assertFailsWith<FirebaseRemoteConfigException> {
                        adapter.updates.collect { received += it }
                    }
                }
            testScheduler.runCurrent()
            val keys = (1..256).map { "k$it" }.toSet()
            val change = mockk<ConfigUpdate>()
            every { change.updatedKeys } returns keys
            listener.captured.onUpdate(change)
            listener.captured.onUpdate(change)
            listener.captured.onError(failure)
            assertEquals(failure, collector.await())
            assertEquals(listOf(PendingUpdate(keys)), received)
            verify(exactly = 1) { registration.remove() }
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
