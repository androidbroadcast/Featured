@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

internal class RuntimeTest {
    private class Remote : RemoteConfig {
        override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
        override val updates = MutableSharedFlow<PendingUpdate>(replay = 1)
        var initialized = 0
        var calls = 0
        var startup: Exception? = null
        var action: suspend () -> UpdateResult = { UpdateResult.Success }

        override suspend fun initialize() {
            initialized++
            startup?.let { throw it }
        }

        override suspend fun refresh(): UpdateResult {
            calls++
            return action()
        }

        fun publish(vararg entries: Pair<String, String>) {
            active.value = activeValues(mapOf(*entries))
        }
    }

    private val limit = generatedParam("limit", 20, 40, "size")
    private val flag = generatedParam("checkout", false, remote = "on")
    private val group = object : ConfigGroup<Pair<Boolean, Int>>({ it[flag] to it[limit] }, { listOf(flag, limit) }) {}

    private class CheckoutSnapshot(
        captured: ConfigSnapshot,
    ) : ConfigGroup.Snapshot(captured)

    @Test
    fun groupReaderAndInspectorUseTheSameFlagDescriptor() =
        runTest {
            val ref = FeatureFlag(flag)
            val checkout = object : ConfigGroup<CheckoutSnapshot>(::CheckoutSnapshot, { listOf(ref.parameter(), limit) }) {}
            val remote = Remote()
            remote.publish("on" to "true", "size" to "7")
            val app = Featured.create { provider(remote) }
            val values = app.configValues
            val captured = values.snapshot(checkout)
            val fields = checkout.parameters()
            assertSame(flag, fields.first())
            assertEquals("on", fields.first().remoteKey)
            val initial = values.observeInspections(fields).first()
            assertEquals(values.inspectAll(fields), initial)
            assertEquals(listOf(true, 7), initial.map { it.value })
            remote.publish("on" to "false", "size" to "9")
            assertEquals(listOf(false, 9), values.inspectAll(fields).map { it.value })
            app.close()
            assertEquals(true, captured[ref.parameter()])
            assertEquals(40, captured.defaultValue(limit))
            assertEquals(initial[1], captured.inspect(limit))
        }

    @Test
    fun resolverMatrix() =
        runTest {
            val remote = Remote()
            val values = Featured.create { provider(remote) }.configValues
            val rows = listOf("00000", "00000", "10101", "11001", "01001", "11111")
            for ((i, row) in rows.withIndex()) {
                val base = i >= 3
                val candidate = listOf(null, "false", "true")[i % 3]
                remote.active.value = activeValues(candidate?.let { mapOf("on" to it) }.orEmpty())
                Policy.entries.forEachIndexed { column, policy ->
                    val param = generatedParam("test", base, remote = "on", policy = policy)
                    val result = row[column] == '1'
                    assertEquals(result, values[param], "$i $policy")
                    assertEquals(result, values.inspect(param).value)
                    assertEquals(result, values.snapshot()[param])
                }
            }
            assertEquals(1, remote.initialized)
            assertEquals(0, remote.calls)
        }

    @Test
    fun decodeBoundsAndProvenance() =
        runTest {
            val remote = Remote()
            val values = Featured.create { provider(remote) }.configValues
            assertEquals(20, limit.defaultValue)
            assertEquals(40, values.defaultValue(limit))
            assertEquals(CandidateStatus.MISSING, values.inspect(limit).candidate)
            for (invalid in listOf("2147483648", "-2147483649", "", "1.1")) {
                remote.publish("size" to invalid)
                assertEquals(ConfigValue(40, Source.DEFAULT, CandidateStatus.INVALID), values.inspect(limit))
            }
            val long = generatedParam("long", 5L, remote = "size")
            val double = generatedParam("double", 2.0, remote = "size")
            val text = generatedParam("text", "base", remote = "title")
            remote.publish("size" to "9223372036854775808")
            assertEquals(5L, values[long])
            for (invalid in listOf("NaN", "-Infinity", "1e999", "bad")) {
                remote.publish("size" to invalid)
                assertEquals(2.0, values[double])
            }
            remote.publish("size" to "0", "title" to "", "on" to "no")
            assertEquals(0, values[limit])
            assertEquals(0L, values[long])
            assertEquals(0.0, values[double])
            assertEquals("", values[text])
            assertEquals(CandidateStatus.INVALID, values.inspect(flag).candidate)
            assertEquals(Source.REMOTE, values.inspect(limit).source)
            var reads = 0
            remote.active.value =
                StableValues {
                    reads++
                    error("read")
                }
            val forced = generatedParam("pin", true, remote = "on", fixed = false)
            assertEquals(ConfigValue(false, Source.FORCED), values.inspect(forced))
            assertFailsWith<IllegalArgumentException> { forced.requireMutable() }
            assertEquals(1, values[generatedParam("silent", 1)])
            assertEquals(2, values[generatedParam("silent", 2, remote = "x", policy = Policy.DefaultOnly)])
            assertEquals(0, reads)
            assertEquals(CandidateStatus.ERROR, values.inspect(limit).candidate)
            remote.active.value = RemoteValues { throw CancellationException() }
            assertFailsWith<CancellationException> { values[limit] }
            assertFailsWith<UnsupportedOperationException> { values.snapshot() }
        }

    @Test
    fun lifecycleAndFailures() =
        runTest {
            val local = Featured.create()
            assertEquals(40, local.configValues.snapshot()[limit])
            assertEquals(CandidateStatus.DISCONNECTED, local.configValues.inspect(limit).candidate)
            assertFailsWith<UnsupportedOperationException> { local.refresh() }
            assertFailsWith<UnsupportedOperationException> { local.fetch() }
            assertFailsWith<UnsupportedOperationException> { local.activate() }
            assertFailsWith<UnsupportedOperationException> { local.updates }
            val remote = Remote()
            assertFailsWith<IllegalStateException> {
                Featured.create {
                    provider(remote)
                    provider(remote)
                }
            }
            remote.startup = CancellationException()
            assertFailsWith<CancellationException> { Featured.create { provider(remote) } }
            val failure = IllegalStateException("offline")
            remote.startup = failure
            val app = Featured.create { provider(remote) }
            assertSame(failure, app.initializationError)
            assertEquals(CandidateStatus.ERROR, app.configValues.inspect(limit).candidate)
            assertFailsWith<UnsupportedOperationException> { app.fetch() }
            assertFailsWith<UnsupportedOperationException> { app.activate() }
            remote.updates.emit(PendingUpdate(setOf("size")))
            assertEquals(setOf("size"), app.updates.first().keys)
            assertEquals(40, app.configValues[limit])
            remote.action = { throw CancellationException() }
            assertFailsWith<CancellationException> { app.refresh() }
            remote.action = {
                remote.publish("size" to "42")
                UpdateResult.Success
            }
            assertEquals(UpdateResult.Success, app.refresh())
            remote.action = { throw failure }
            assertEquals(UpdateResult.Failure(failure), app.refresh())
            assertEquals(42, app.configValues[limit])
            app.close()
            assertFailsWith<IllegalStateException> { app.refresh() }
        }

    @Test
    fun parallelRefreshWithoutQueue() =
        runTest {
            val remote = Remote()
            val gate = CompletableDeferred<Unit>()
            remote.action = {
                if (remote.calls == 3) gate.complete(Unit)
                gate.await()
                UpdateResult.NoChanges
            }
            val app = Featured.create { provider(remote) }
            assertNull(app.initializationError)
            assertEquals(List(3) { UpdateResult.NoChanges }, List(3) { async { app.refresh() } }.awaitAll())
            assertEquals(3, remote.calls)
        }

    @Test
    fun closingTheInitiatorDoesNotCancelAnAppOwnedRefreshOrTearASnapshot() =
        runTest {
            val remote = Remote()
            val started = CompletableDeferred<Unit>()
            val publish = CompletableDeferred<Unit>()
            remote.publish("size" to "42", "on" to "true")
            remote.action = {
                started.complete(Unit)
                publish.await()
                remote.publish("size" to "71", "on" to "false")
                UpdateResult.Success
            }
            val caller = Featured.create { provider(remote) }
            val peer = Featured.create { provider(remote) }
            val refresh = async { caller.refresh() }
            started.await()
            val frozen = caller.configValues.snapshot()
            peer.configValues.snapshots(group).test {
                assertEquals(true to 42, awaitItem())
                caller.close()
                caller.close()
                assertFailsWith<IllegalStateException> { caller.refresh() }
                publish.complete(Unit)
                assertEquals(UpdateResult.Success, refresh.await())
                assertEquals(false to 71, awaitItem())
                peer.close()
                awaitComplete()
            }
            assertEquals(1, remote.calls)
            assertEquals(0, remote.active.subscriptionCount.value)
            assertEquals(true to 42, frozen[flag] to frozen[limit])
        }

    @Test
    fun coherentPublicationAndClose() =
        runTest {
            val remote = Remote()
            val app = Featured.create { provider(remote) }
            val values = app.configValues
            val peer = Featured.create { provider(remote) }
            val old = values.snapshot()
            assertEquals(false to 40, values.snapshot(group))
            values.snapshots(group).test {
                assertEquals(false to 40, awaitItem())
                remote.publish("on" to "true", "size" to "42")
                assertEquals(true to 42, awaitItem())
                remote.publish("on" to "true", "size" to "42", "other" to "x")
                testScheduler.runCurrent()
                expectNoEvents()
                app.close()
                awaitComplete()
            }
            assertEquals(Source.DEFAULT, old.inspect(limit).source)
            assertEquals(40, old[limit])
            peer.configValues.observe(limit).test {
                assertEquals(42, awaitItem())
                remote.publish("size" to "40")
                assertEquals(40, awaitItem())
                remote.publish()
                testScheduler.runCurrent()
                expectNoEvents()
                assertEquals(Source.DEFAULT, peer.configValues.inspect(limit).source)
                peer.close()
                awaitComplete()
            }
            assertEquals(0, remote.calls)
        }

    @Test
    fun layerChangesDuringCaptureAreRetried() =
        runTest {
            val stateFlow = MutableStateFlow(Layer(mapOf("limit" to "6")))
            var preparations = 0
            val layer =
                object : LayerBinding {
                    override val state = stateFlow

                    override suspend fun prepare() {
                        preparations++
                    }
                }
            val remote = Remote()
            var reads = 0
            val provider =
                object : RemoteConfig {
                    override val active: MutableStateFlow<RemoteValues>
                        get() {
                            if (++reads == 1) {
                                stateFlow.value = Layer(emptyMap())
                                remote.publish("size" to "71")
                            }
                            return remote.active
                        }

                    override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
                }
            val app =
                Featured.create {
                    bind(layer)
                    provider(provider)
                }
            val frozen = app.configValues.snapshot()
            assertEquals(2, reads)
            assertEquals(71, frozen[limit])
            assertEquals(1, preparations)
            assertSame(layer, app.configValues.binding)
            stateFlow.value = Layer(mapOf("limit" to "6"))
            assertEquals(ConfigValue(6, Source.OVERRIDE), app.configValues.inspect(limit))
            assertEquals(6, ConfigValues.isolated(layer)[limit])
            assertEquals(71, frozen[limit])
            limit.requireMutable()
            assertFailsWith<IllegalStateException> {
                Featured.create {
                    bind(layer)
                    bind(layer)
                }
            }
            assertFailsWith<UnsupportedOperationException> { app.updates }
            assertEquals(UpdateResult.NoChanges, app.refresh())
            app.close()
            app.configValues.observe(limit).test { awaitComplete() }
        }

    @Test
    fun activationDuringFirstReadIsObservedAndCloseDetaches() =
        runTest {
            val remote = Remote()
            remote.active.value =
                StableValues {
                    remote.publish("size" to "42")
                    "41"
                }
            val app = Featured.create { provider(remote) }
            val values = app.configValues
            values.observe(limit).test {
                assertEquals(41, awaitItem())
                assertEquals(42, awaitItem())
                assertEquals(1, remote.active.subscriptionCount.value)
                repeat(100) {
                    assertEquals(42, values[limit])
                    assertEquals(42, values.snapshot()[limit])
                }
                assertEquals(0, remote.calls)
                app.close()
                awaitComplete()
                assertEquals(0, remote.active.subscriptionCount.value)
            }
        }

    @Test
    fun newActiveVersionSupersedesFailedInitializationAcrossSessions() =
        runTest {
            val offline = IllegalStateException("offline")
            val remote = Remote().apply { startup = offline }
            val first = Featured.create { provider(remote) }
            val before = first.configValues.snapshot()
            remote.startup = null
            val peer = Featured.create { provider(remote) }
            val failed = ConfigValue(40, Source.DEFAULT, CandidateStatus.ERROR)
            val missing = ConfigValue(40, Source.DEFAULT, CandidateStatus.MISSING)

            remote.action = { UpdateResult.Failure(offline) }
            assertEquals(UpdateResult.Failure(offline), peer.refresh())
            assertEquals(failed, first.configValues.inspect(limit))
            remote.action = {
                remote.publish()
                UpdateResult.Success
            }
            first.configValues.observe(limit).test {
                assertEquals(40, awaitItem())
                assertEquals(UpdateResult.Success, peer.refresh())
                assertEquals(missing, peer.configValues.inspect(limit))
                assertEquals(missing, first.configValues.inspect(limit))
                testScheduler.runCurrent()
                expectNoEvents()
                remote.publish("size" to "42")
                assertEquals(42, awaitItem())
                val inserted = first.configValues.snapshot()
                peer.close()
                remote.publish()
                assertEquals(40, awaitItem())
                assertEquals(missing, first.configValues.inspect(limit))
                assertEquals(ConfigValue(42, Source.REMOTE, CandidateStatus.PRESENT), inserted.inspect(limit))
                first.close()
                awaitComplete()
            }
            assertSame(offline, first.initializationError)
            assertNull(peer.initializationError)
            assertEquals(failed, before.inspect(limit))
        }

    @Test
    fun fetchDoesNotHealAnUnavailableActiveSource() =
        runTest {
            val notification = PendingUpdate(setOf("size"))
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
                    override val updates = flowOf(notification)

                    override suspend fun initialize(): Unit = error("no cache")

                    override suspend fun fetch(): UpdateResult = UpdateResult.Success

                    override suspend fun activate(): UpdateResult = UpdateResult.NoChanges

                    override suspend fun refresh(): UpdateResult = activate()
                }
            val app = Featured.create { provider(remote) }
            val before = app.configValues.snapshot()
            assertEquals(UpdateResult.Success, app.fetch())
            app.updates.test {
                assertEquals(notification, awaitItem())
                awaitComplete()
            }
            assertEquals(CandidateStatus.ERROR, app.configValues.inspect(limit).candidate)
            assertEquals(UpdateResult.NoChanges, app.activate())
            assertEquals(CandidateStatus.MISSING, app.configValues.inspect(limit).candidate)
            app.close()
            assertEquals(CandidateStatus.ERROR, before.inspect(limit).candidate)
        }
}
