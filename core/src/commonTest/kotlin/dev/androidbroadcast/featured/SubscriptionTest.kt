@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class SubscriptionTest {
    private val limit = generatedParam("limit", 20, remote = "size")
    private val fixed = generatedParam("fixed", true, remote = "contradiction", fixed = false)
    private val group = object : ConfigGroup<Pair<Int, Boolean>>({ it[limit] to it[fixed] }, { listOf(limit, fixed) }) {}

    private class Remote(
        override val updates: Flow<PendingUpdate> = flow {},
    ) : RemoteConfig {
        override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
        val entered = CompletableDeferred<Unit>()
        val publish = CompletableDeferred<Unit>()
        val published = CompletableDeferred<Unit>()

        override suspend fun initialize(): Unit = error("No stored values")

        override suspend fun refresh(): UpdateResult = error("Unexpected refresh")

        override suspend fun activate(): UpdateResult {
            entered.complete(Unit)
            publish.await()
            val batch = mutableMapOf("size" to "70", "contradiction" to "true")
            active.value = activeValues(batch)
            batch.clear()
            published.complete(Unit)
            awaitCancellation()
        }
    }

    @Test
    fun providerCancellationReachesSubscriberAndAnotherCollectionCanRecover() =
        runTest {
            var attempts = 0
            val change = PendingUpdate(setOf("size"))
            val remote =
                Remote(
                    flow {
                        emit(change)
                        if (++attempts == 1) throw CancellationException("Provider stopped")
                    },
                )
            Featured.create { provider(remote) }.use { session ->
                val delivered = mutableListOf<PendingUpdate>()
                val failure = assertFailsWith<CancellationException> { session.updates.toList(delivered) }
                assertEquals("Provider stopped", failure.message)
                assertEquals(listOf(change), delivered)
                assertEquals(listOf(change), session.updates.toList())
            }
        }

    @Test
    fun providerCancellationBeforeTheWatcherRunsIsPreservedEvenIfTheSessionCloses() =
        runTest {
            lateinit var session: Featured
            val remote =
                Remote(
                    flow {
                        session.close()
                        throw CancellationException("Provider stopped")
                    },
                )
            session = Featured.create { provider(remote) }
            val failure = assertFailsWith<CancellationException> { session.updates.toList() }
            assertEquals("Provider stopped", failure.message)
            assertTrue(session.updates.toList().isEmpty())
        }

    @Test
    fun sessionCloseCompletesPendingUpdatesAndDetachesTheProvider() =
        runTest {
            val detached = CompletableDeferred<Unit>()
            val change = PendingUpdate()
            val remote =
                Remote(
                    flow {
                        try {
                            emit(change)
                            awaitCancellation()
                        } finally {
                            detached.complete(Unit)
                        }
                    },
                )
            val session = Featured.create { provider(remote) }
            session.updates.test {
                assertEquals(change, awaitItem())
                session.close()
                awaitComplete()
                assertTrue(detached.isCompleted)
            }
            assertTrue(session.updates.toList().isEmpty())
        }

    @Test
    fun cancellationBeforePublicationKeepsFailureAndCancellationAfterwardsPreservesTheNewVersion() =
        runTest {
            val remote = Remote()
            Featured.create { provider(remote) }.use { session ->
                val values = session.configValues
                assertEquals(ConfigValue(false, Source.FORCED), values.inspect(fixed))
                val original = values.snapshot()
                val cancelled = async { session.activate() }
                remote.entered.await()
                cancelled.cancelAndJoin()
                assertTrue(cancelled.isCancelled)
                assertEquals(CandidateStatus.ERROR, values.inspect(limit).candidate)
                Featured.create { provider(remote) }.use { peer ->
                    peer.configValues.snapshots(group).test {
                        assertEquals(20 to false, awaitItem())
                        val next = async { session.activate() }
                        remote.publish.complete(Unit)
                        remote.published.await()
                        next.cancelAndJoin()
                        assertTrue(next.isCancelled)
                        assertEquals(70 to false, awaitItem())
                        assertEquals(70 to false, values.snapshot(group))
                        assertEquals(ConfigValue(70, Source.REMOTE, CandidateStatus.PRESENT), values.inspect(limit))
                        val recovered = peer.configValues.snapshot()
                        peer.close()
                        awaitComplete()
                        assertEquals(70, recovered[limit])
                        assertEquals(20, original[limit])
                        assertEquals(CandidateStatus.ERROR, original.inspect(limit).candidate)
                    }
                }
            }
            assertEquals(0, remote.active.subscriptionCount.value)
        }
}
