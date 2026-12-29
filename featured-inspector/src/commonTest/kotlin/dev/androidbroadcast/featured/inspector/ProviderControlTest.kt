@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class ProviderControlTest {
    private val count = generatedParam("amount", 20, remote = "size")
    private val groups = mapOf("Checkout" to groupOf(count))
    private val flags = inspectorFlags(groups)
    private val all = InspectorCommand.entries.toSet()

    @Test
    fun noProviderAndRefreshOnlyNeverProbeSupportOrRegisterAListener() =
        runTest {
            val offline = Featured.create()
            val absent = ProviderControl(InspectorHost(offline, commands = all), false)
            assertTrue(absent.available.isEmpty())
            assertFailsWith<IllegalArgumentException> { absent.run(InspectorCommand.Refresh) }
            var calls = 0
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
                    override val updates: Flow<PendingUpdate> get() = error("No listener")

                    override suspend fun initialize() = error("SENTINEL")

                    override suspend fun refresh(): UpdateResult {
                        calls++
                        return if (calls == 1) UpdateResult.Failure(IllegalStateException("SENTINEL")) else UpdateResult.NoChanges
                    }
                }
            val session = Featured.create { provider(remote) }
            val host = InspectorHost(session, commands = setOf(InspectorCommand.Refresh))
            val state = InspectorState(session.configValues, groups, flags, true, this, host)
            val provider = state.provider
            assertTrue(state.initial.initializationFailed)
            assertNull(provider.status.value.last)
            assertEquals(0, calls)
            assertFailsWith<IllegalArgumentException> { provider.run(InspectorCommand.Fetch) }
            assertEquals(Outcome.Failure, provider.run(InspectorCommand.Refresh))
            assertEquals(1, calls)
            assertFalse("SENTINEL" in provider.status.value.toString())
            assertEquals(Outcome.NoChanges, provider.run(InspectorCommand.Refresh))
            assertEquals(2, calls)
            assertEquals(true, provider.openingFailed)
            assertFalse(session.configValues.diagnosticFrame(listOf(count)).initializationFailed)
            val mistaken = ProviderControl(InspectorHost(session, commands = all), true)
            assertEquals(Outcome.Unsupported, mistaken.run(InspectorCommand.Fetch))
            assertTrue(InspectorCommand.Fetch in mistaken.status.value.unsupported)
            assertFailsWith<IllegalArgumentException> { mistaken.run(InspectorCommand.Fetch) }
        }

    @Test
    fun stagedPendingAndActiveAreIndependentAndEachCommandRunsOnce() =
        runTest {
            val remote = TestRemoteConfig(mapOf("size" to "42"))
            val session = Featured.create { provider(remote) }
            val notifications = MutableStateFlow<PendingUpdate?>(PendingUpdate(null))
            val host = InspectorHost(session, commands = all, pending = notifications)
            val provider = ProviderControl(host, true)
            assertEquals(PendingUpdate(null), host.pending?.value)
            assertEquals(0, remote.fetchCount + remote.activateCount + remote.refreshCount)
            remote.failNextRefresh(IllegalStateException("failed"))
            assertEquals(Outcome.Failure, provider.run(InspectorCommand.Refresh))
            assertEquals(42, session.configValues[count])
            assertEquals(1, remote.refreshCount)
            remote.respondWith(mapOf("size" to "70"))
            assertEquals(Outcome.Success, provider.run(InspectorCommand.Fetch))
            assertEquals(1, remote.fetchCount)
            assertEquals(true, provider.status.value.staged)
            assertEquals(42, session.configValues[count])
            assertEquals(PendingUpdate(null), notifications.value)
            assertEquals(Outcome.Success, provider.run(InspectorCommand.Activate))
            assertEquals(1, remote.activateCount)
            assertEquals(false, provider.status.value.staged)
            assertEquals(70, session.configValues[count])
            assertTrue(checkNotNull(provider.status.value.last).millis >= 0)
        }

    @Test
    fun closingSessionDropsPreviewsAndCancelsInFlightActions() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(activeValues(mapOf("size" to "42")))

                    override suspend fun refresh(): UpdateResult {
                        started.complete(Unit)
                        awaitCancellation()
                    }
                }
            val session = Featured.create { provider(remote) }
            val host = InspectorHost(session, historyLimit = 3, commands = setOf(InspectorCommand.Refresh))
            val state = InspectorState(session.configValues, groups, flags, true, this, host)
            val observations = launch(start = CoroutineStart.UNDISPATCHED) { state.frames.collect() }
            state.first = state.history.snapshot()
            state.preview = "Private preview"
            state.panel = Panel.Changes
            state.execute(InspectorCommand.Refresh)
            started.await()
            session.close()
            observations.join()
            testScheduler.runCurrent()
            assertTrue(state.closed)
            assertEquals(
                Outcome.Cancelled,
                state.provider.status.value.last
                    ?.outcome,
            )
            assertNull(state.first)
            assertNull(state.panel)
            assertNull(state.preview)
            assertNull(state.history.snapshot())
            assertTrue(
                state.history.entries.value
                    .isEmpty(),
            )
            state.reviewReset()
            assertNull(state.review)
        }

    @Test
    fun switchingAccountsDiscardsCommandsAndPreviewsAndPropagatesCancellation() =
        runTest {
            val started = CompletableDeferred<Unit>()
            var attempts = 0
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))

                    override suspend fun refresh(): UpdateResult {
                        attempts++
                        started.complete(Unit)
                        awaitCancellation()
                    }
                }
            val old = Featured.create { provider(remote) }
            val host = InspectorHost(old, commands = setOf(InspectorCommand.Refresh))
            val oldState = InspectorState(old.configValues, groups, flags, false, this, host)
            oldState.preview = "old preview"
            val command = launch(start = CoroutineStart.UNDISPATCHED) { oldState.provider.run(InspectorCommand.Refresh) }
            started.await()
            assertFailsWith<IllegalStateException> { oldState.provider.run(InspectorCommand.Refresh) }
            val next = Featured.create()
            assertFailsWith<IllegalArgumentException> { InspectorState(next.configValues, groups, flags, false, this, host) }
            val fresh = InspectorState(next.configValues, groups, flags, false, this, InspectorHost(next))
            command.cancelAndJoin()
            old.close()
            assertEquals(1, attempts)
            assertEquals(
                Outcome.Cancelled,
                oldState.provider.status.value.last
                    ?.outcome,
            )
            assertNull(fresh.provider.status.value.last)
            assertNull(fresh.preview)
            assertFalse(fresh.editor.canUndo.value)
        }
}
