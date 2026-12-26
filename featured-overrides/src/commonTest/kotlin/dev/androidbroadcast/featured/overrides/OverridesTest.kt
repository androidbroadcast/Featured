@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import app.cash.turbine.test
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class OverridesTest {
    private val size = generatedParam("limit", 20, 40, "size")
    private val other = generatedParam("another", 20, 40, "size")
    private val fixed = generatedParam("forced", true, fixed = false)

    private class Remote(
        initial: Int,
    ) : RemoteConfig {
        override val active = MutableStateFlow<RemoteValues>(activeValues(mapOf("size" to initial.toString())))

        override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges

        fun publish(value: Int) {
            active.value = activeValues(mapOf("size" to value.toString()))
        }
    }

    private class Store : OverrideStorage {
        var entries = emptyMap<String, String>()
        var fail = false
        var failRemoving: String? = null
        var clears = 0
        var waits: suspend () -> Unit = {}

        override suspend fun load(): Map<String, String> {
            check(!fail)
            return entries
        }

        override suspend fun set(
            key: String,
            value: String,
        ) {
            waits()
            check(!fail)
            entries += key to value
        }

        override suspend fun remove(key: String) {
            check(!fail && key != failRemoving)
            entries -= key
        }

        override suspend fun clear() {
            waits()
            check(!fail)
            clears++
            entries = emptyMap()
        }
    }

    @Test
    fun resetAllRestoresEachAccountsLatestResolutionInOnePublication() =
        runTest {
            val store = Store()
            val shared = FeaturedOverrides(store)
            val params = listOf(size, other)
            Featured.create { overrides(shared) }.use { offline ->
                Featured
                    .create {
                        overrides(shared)
                        provider(Remote(71))
                    }.use { online ->
                        val writer = offline.configValues
                        val peer = online.configValues
                        writer.override(size, 6)
                        writer.override(other, 7)
                        val frozen = peer.snapshot()
                        peer.observeInspections(params).test {
                            assertEquals(listOf(6, 7), awaitItem().map { it.value })
                            store.fail = true
                            assertFailsWith<IllegalStateException> { writer.resetOverrides(params) }
                            assertEquals(mapOf("limit" to "6", "another" to "7"), store.entries)
                            expectNoEvents()
                            store.fail = false
                            writer.resetOverrides(params)
                            assertEquals(listOf(71, 71), awaitItem().map { it.value })
                            assertEquals(Source.REMOTE, peer.inspect(size).source)
                            assertEquals(Source.DEFAULT, writer.inspect(other).source)
                            assertEquals(40, writer[size])
                            assertEquals(6, frozen[size])
                            writer.resetOverrides(params)
                            assertEquals(1, store.clears)
                            assertEquals(emptyMap(), store.entries)
                            expectNoEvents()
                        }
                    }
            }
        }

    @Test
    fun closingTheWriterDuringResetFinishesPersistenceAndPublication() =
        runTest {
            val initial = mapOf("limit" to "6", "another" to "7")
            val store = Store().apply { entries = initial }
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            store.waits = {
                started.complete(Unit)
                finish.await()
            }
            val shared = FeaturedOverrides(store)
            val writer = Featured.create { overrides(shared) }
            Featured.create { overrides(shared) }.use { peer ->
                val reset = async { writer.configValues.resetOverrides(listOf(size, other)) }
                started.await()
                reset.cancel()
                writer.close()
                assertEquals(initial, store.entries)
                assertEquals(6, peer.configValues[size])
                assertEquals(7, peer.configValues[other])
                finish.complete(Unit)
                reset.join()
                assertEquals(1, store.clears)
                assertEquals(emptyMap(), store.entries)
                assertEquals(40, peer.configValues[size])
                assertEquals(40, peer.configValues[other])
            }
        }

    @Test
    fun scopedResetPreservesOtherGroupsAndPublishesSuccessfulRemovalsOnFailure() =
        runTest {
            val store = Store().apply { entries = mapOf("limit" to "6", "another" to "7", "unrelated" to "8") }
            Featured.create { overrides(FeaturedOverrides(store)) }.use { session ->
                val values = session.configValues
                assertFailsWith<IllegalArgumentException> { values.resetOverrides(listOf(size, fixed)) }
                assertEquals(6, values[size])
                store.failRemoving = other.key
                val params = listOf(size, other, size)
                assertFailsWith<IllegalStateException> { values.resetOverrides(params) }
                assertEquals(mapOf("another" to "7", "unrelated" to "8"), store.entries)
                assertEquals(40, values[size])
                assertEquals(7, values[other])
                store.failRemoving = null
                values.resetOverrides(params)
                assertEquals(mapOf("unrelated" to "8"), store.entries)
                assertEquals(40, values[other])
                assertEquals(0, store.clears)
            }
        }

    @Test
    fun flagReferencesShareWritesAndRejectFixedFlags() =
        runTest {
            val param = generatedParam("express", false)
            val flag = FeatureFlag(param)
            val store = Store()
            val shared = FeaturedOverrides(store)
            Featured.create { overrides(shared) }.use { first ->
                Featured.create { overrides(shared) }.use { second ->
                    first.configValues.override(flag, true)
                    assertEquals(true, second.configValues[param])
                    second.configValues.resetOverride(flag)
                    assertEquals(false, first.configValues[param])
                    assertFailsWith<IllegalArgumentException> { first.configValues.override(FeatureFlag(fixed), true) }
                    assertFailsWith<IllegalArgumentException> { second.configValues.resetOverride(FeatureFlag(fixed)) }
                    assertEquals(emptyMap(), store.entries)
                }
            }
        }

    @Test
    fun accountsShareWritesButRecoverTheirOwnActiveData() =
        runTest {
            val store = Store()
            val shared = FeaturedOverrides(store)
            val a = Remote(42)
            val b = Remote(50)
            val alice =
                Featured.create {
                    provider(a)
                    overrides(shared)
                }
            val bob =
                Featured.create {
                    provider(b)
                    overrides(shared)
                }
            val left = alice.configValues
            val right = bob.configValues
            right.observe(size).test {
                assertEquals(50, awaitItem())
                left.override(size, 6)
                assertEquals(6, awaitItem())
                assertEquals(50, right[other])
                val old = left.snapshot()
                a.publish(71)
                b.publish(70)
                assertEquals(6, left[size])
                assertEquals(6, right[size])
                right.resetOverride(size)
                assertEquals(70, awaitItem())
                assertEquals(71, left[size])
                left.override(size, 71)
                assertEquals(Source.OVERRIDE, left.inspect(size).source)
                assertEquals(71, awaitItem())
                alice.close()
                right.resetOverride(size)
                assertEquals(70, awaitItem())
                assertEquals(6, old[size])
                bob.close()
                awaitComplete()
            }
        }

    @Test
    fun cancellationFinishesAnAcceptedWriteButDropsAQueuedWrite() =
        runTest {
            val store = Store()
            val shared = FeaturedOverrides(store)
            val writer = Featured.create { overrides(shared) }
            val reader = Featured.create { overrides(shared) }
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            store.waits = {
                started.complete(Unit)
                finish.await()
            }
            val before = reader.configValues.snapshot()
            val accepted = async { writer.configValues.override(size, 6) }
            started.await()
            val queued = async(start = CoroutineStart.UNDISPATCHED) { reader.configValues.override(size, 7) }
            queued.cancelAndJoin()
            accepted.cancel()
            writer.close()
            assertEquals(40, reader.configValues[size])
            assertEquals(emptyMap(), store.entries)
            finish.complete(Unit)
            accepted.join()
            assertEquals("6", store.entries["limit"])
            assertEquals(6, reader.configValues[size])
            assertEquals(40, before[size])
            reader.close()
            Featured.create { overrides(FeaturedOverrides(store)) }.use { reopened ->
                assertEquals(6, reopened.configValues[size])
                reopened.configValues.resetOverride(size)
                assertEquals(40, reopened.configValues[size])
            }
        }

    @Test
    fun failedPersistenceAndConcurrentChanges() =
        runTest {
            val store = Store()
            val shared = FeaturedOverrides(store)
            store.fail = true
            assertFailsWith<IllegalStateException> { Featured.create { overrides(shared) } }
            store.fail = false
            val remote = Remote(42)
            val values =
                Featured
                    .create {
                        provider(remote)
                        overrides(shared)
                    }.configValues
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            store.waits = {
                entered.complete(Unit)
                gate.await()
            }
            val first = async { values.override(size, 6) }
            entered.await()
            val next = async { values.override(size, 7) }
            remote.publish(71)
            val during = values.snapshot()
            assertEquals(71, values[size])
            gate.complete(Unit)
            first.await()
            next.await()
            assertEquals(71, during[size])
            assertEquals(7, values[size])
            store.fail = true
            assertFailsWith<IllegalStateException> { values.override(size, 4) }
            assertFailsWith<IllegalStateException> { values.resetOverride(size) }
            assertEquals(7, values[size])
            assertEquals("7", store.entries["limit"])
            assertFailsWith<IllegalArgumentException> { values.override(fixed, false) }
            assertFailsWith<IllegalArgumentException> { values.resetOverride(fixed) }
            assertFailsWith<IllegalArgumentException> { values.override(generatedParam("ratio", 1.0), Double.NaN) }
            assertFailsWith<IllegalStateException> { Featured.create().configValues.override(size, 3) }
        }
}
