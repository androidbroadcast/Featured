@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.firebase

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.ConfigUpdateListenerRegistration
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigInfo
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.PendingUpdate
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal fun firebaseCandidate(
    value: String,
    origin: Int = FirebaseRemoteConfig.VALUE_SOURCE_REMOTE,
): FirebaseRemoteConfigValue {
    val result = mockk<FirebaseRemoteConfigValue>()
    every { result.source } returns origin
    every { result.asString() } returns value
    return result
}

// These four cases also run against the published alpha01 binaries.
internal class Alpha01FirebaseTest {
    private val sdk = mockk<FirebaseRemoteConfig>()
    private val adapter = FirebaseConfigValueProvider(sdk)

    @Test
    fun cancelledActivationKeepsPublicationOrderedWithReload() =
        runTest {
            val pending = TaskCompletionSource<Boolean>()
            val a = mapOf("size" to firebaseCandidate("42"))
            val b = mapOf("size" to firebaseCandidate("71"))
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
            every { sdk.all } returns mapOf("size" to firebaseCandidate("71"))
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
    fun cancellationDuringCaptureStillPublishesTheCompleteVersion() =
        runTest {
            val capturing = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val b = mapOf("size" to firebaseCandidate("71"), "title" to firebaseCandidate(""))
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
}
