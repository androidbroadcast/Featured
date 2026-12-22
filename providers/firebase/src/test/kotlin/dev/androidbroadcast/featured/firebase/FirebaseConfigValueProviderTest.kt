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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    fun cancelledActivationKeepsPublicationOrderedWithReload() =
        runTest {
            val pending = TaskCompletionSource<Boolean>()
            val a = mapOf("size" to candidate("42"))
            val b = mapOf("size" to candidate("71"))
            every { sdk.ensureInitialized() } returns Tasks.forResult(mockk<FirebaseRemoteConfigInfo>())
            every { sdk.all } answers { if (pending.task.isComplete) b else a }
            every { sdk.activate() } returns pending.task
            every { sdk.fetch() } returns Tasks.forResult<Void>(null)
            val limit = generatedParam("limit", 20, remote = "size")
            Featured.create { provider(adapter) }.use { session ->
                val old = session.configValues.snapshot()
                val activation = async(start = CoroutineStart.UNDISPATCHED) { session.activate() }
                activation.cancelAndJoin()
                assertFailsWith<CancellationException> { activation.await() }
                val reload = async(start = CoroutineStart.UNDISPATCHED) { adapter.reloadActive() }
                assertEquals(UpdateResult.Success, session.fetch())
                assertEquals(42, session.configValues[limit])
                pending.setResult(true)
                reload.await()
                assertEquals(71, session.configValues[limit])
                assertEquals(42, old[limit])
                verify(exactly = 1) { sdk.activate() }
                verify(exactly = 1) { sdk.fetch() }
                verify(exactly = 3) { sdk.all }
            }
        }

    @Test
    fun cancelledWaiterCannotLetAnotherActivationOvertakeTheSdkTask() =
        runTest {
            val pending = TaskCompletionSource<Boolean>()
            val failure = IllegalStateException("activation failed")
            every { sdk.activate() } returns pending.task andThen Tasks.forException(failure)
            every { sdk.all } returns mapOf("size" to candidate("71"))
            val first = async(start = CoroutineStart.UNDISPATCHED) { adapter.activate() }
            first.cancelAndJoin()
            val second = async(start = CoroutineStart.UNDISPATCHED) { assertFailsWith<IllegalStateException> { adapter.activate() } }
            try {
                verify(exactly = 1) { sdk.activate() }
            } finally {
                pending.setResult(true)
            }
            assertEquals(failure.message, second.await().message)
            assertEquals("71", adapter.active.value["size"])
            verify(exactly = 1) { sdk.all }
        }

    @Test
    fun cancellingAQueuedActivationDoesNotStartAnotherSdkTask() =
        runTest {
            val pending = TaskCompletionSource<Boolean>()
            every { sdk.activate() } returns pending.task
            every { sdk.all } returns mapOf("size" to candidate("71"))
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
            every { sdk.all } returns mapOf("size" to candidate("42"))
            assertFailsWith<CancellationException> { adapter.activate() }
            assertEquals(failure, assertFailsWith<IllegalArgumentException> { adapter.activate() })
            assertEquals(UpdateResult.NoChanges, adapter.activate())
            assertEquals("42", adapter.active.value["size"])
            verify(exactly = 1) { sdk.all }
        }

    @Test
    fun cancellationDuringCaptureStillPublishesTheCompleteVersion() =
        runTest {
            val capturing = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val b = mapOf("size" to candidate("71"), "title" to candidate(""))
            every { sdk.activate() } returns Tasks.forResult(true)
            every { sdk.all } answers {
                capturing.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
                b
            } andThenThrows IllegalStateException("capture failed")
            val first = async { adapter.activate() }
            capturing.await()
            try {
                first.cancel()
                assertEquals(null, adapter.active.value["size"])
            } finally {
                release.countDown()
            }
            assertFailsWith<CancellationException> { first.await() }
            assertFailsWith<IllegalStateException> { adapter.activate() }
            assertEquals("71", adapter.active.value["size"])
            assertEquals("", adapter.active.value["title"])
        }

    @Test
    fun slowCollectorRetainsDisjointPendingKeysAndDetaches() =
        runTest {
            val listener = slot<ConfigUpdateListener>()
            val registration = mockk<ConfigUpdateListenerRegistration>(relaxed = true)
            every { sdk.addOnConfigUpdateListener(capture(listener)) } returns registration
            val paused = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val received = mutableListOf<PendingUpdate>()
            val job =
                launch {
                    adapter.updates.collect {
                        received += it
                        paused.complete(Unit)
                        resume.await()
                    }
                }
            testScheduler.runCurrent()
            val change = mockk<ConfigUpdate>()
            var key = "start"
            every { change.updatedKeys } answers { setOf(key) }
            listener.captured.onUpdate(change)
            paused.await()
            val keys = (1..200).map { "key$it" }
            for (next in keys) {
                key = next
                listener.captured.onUpdate(change)
            }
            resume.complete(Unit)
            testScheduler.runCurrent()
            job.cancelAndJoin()
            assertEquals(setOf("start"), received.first().keys)
            assertEquals(keys.toSet(), received.drop(1).flatMap { it.keys.orEmpty() }.toSet())
            verify(exactly = 1) { registration.remove() }
            verify(exactly = 0) { sdk.activate() }
            verify(exactly = 0) { sdk.fetch() }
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
