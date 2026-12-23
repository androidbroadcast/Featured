@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

internal class InitializationTest {
    private val limit = generatedParam("limit", 30, remote = "size")
    private val version = generatedParam("version", 0, remote = "v")

    private class Remote : RemoteConfig {
        private val versions = MutableStateFlow<RemoteValues>(activeValues(mapOf("v" to "1")))
        var onOpening: suspend () -> Unit = {}
        var beforeRead: (() -> Unit)? = null

        override val active: MutableStateFlow<RemoteValues>
            get() {
                beforeRead?.let {
                    beforeRead = null
                    it()
                }
                return versions
            }

        override suspend fun initialize() = onOpening()

        fun publish() {
            versions.value = activeValues(mapOf("v" to "2"))
        }

        override suspend fun refresh(): UpdateResult {
            publish()
            return UpdateResult.Success
        }
    }

    @Test
    fun publicationBetweenFailureAndVersionReadWins() =
        runTest {
            val remote = Remote()
            val failure = IllegalStateException("opening failed")
            Featured.create { provider(remote) }.use { peer ->
                remote.onOpening = {
                    // Model a context switch immediately after initialize throws.
                    remote.beforeRead = remote::publish
                    throw failure
                }
                Featured.create { provider(remote) }.use { opening ->
                    assertSame(failure, opening.initializationError)
                    val a = opening.configValues.snapshot()
                    val b = peer.configValues.snapshot()
                    assertEquals(2, a[version])
                    assertEquals(2, b[version])
                    assertEquals(CandidateStatus.MISSING, b.inspect(limit).candidate)
                    assertEquals(b.inspect(limit), a.inspect(limit))
                }
            }
        }

    @Test
    fun peerCanPublishWhileInitializationIsSuspended() =
        runTest {
            val remote = Remote()
            val entered = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            Featured.create { provider(remote) }.use { peer ->
                remote.onOpening = {
                    entered.complete(Unit)
                    resume.await()
                    error("startup failed")
                }
                val next = async { Featured.create { provider(remote) } }
                entered.await()
                assertEquals(UpdateResult.Success, peer.refresh())
                resume.complete(Unit)
                next.await().use {
                    assertEquals(CandidateStatus.MISSING, it.configValues.inspect(limit).candidate)
                    assertEquals(2, it.configValues[version])
                }
            }
        }

    @Test
    fun publishingDuringFailedInitializationSupersedesTheOpeningVersion() =
        runTest {
            val remote = Remote()
            val failure = IllegalStateException("partial startup")
            remote.onOpening = {
                remote.publish()
                throw failure
            }
            Featured.create { provider(remote) }.use {
                assertSame(failure, it.initializationError)
                assertEquals(2, it.configValues[version])
                assertEquals(CandidateStatus.MISSING, it.configValues.inspect(limit).candidate)
            }
        }
}
