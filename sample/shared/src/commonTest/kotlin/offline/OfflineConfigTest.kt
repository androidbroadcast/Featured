package dev.androidbroadcast.featured.sample.offline

import app.cash.turbine.test
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.overrides.OverrideEditor
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Disk(
    var record: Confirmation? = null,
) : SnapshotStore {
    var readError: Exception? = null
    var readOnly = false
    var beforeRead: suspend () -> Unit = {}
    var beforeWrite: suspend () -> Unit = {}

    override suspend fun read(): Confirmation? {
        beforeRead()
        readError?.let { throw it }
        return record
    }

    override suspend fun replace(snapshot: Confirmation) {
        beforeWrite()
        check(!readOnly) { "Disk full" }
        record = snapshot
        readError = null
    }
}

private class Server {
    var next: Confirmation? = null
    var calls = 0

    suspend fun request(): Confirmation {
        calls++
        return next ?: error("Offline")
    }
}

private suspend fun open(
    disk: Disk,
    server: Server,
    reuse: Boolean,
    now: Long = 1,
): Featured {
    val remote = OfflineConfig(disk, { reuse && it.validUntil > now }, server::request)
    return Featured.create { provider(remote) }
}

private fun Featured.checkDecision(
    expected: Boolean?,
    absent: CandidateStatus = CandidateStatus.MISSING,
) {
    assertEquals(expected == true, configValues.isNewCheckoutEnabled())
    // Test-only diagnostics. Production has neither an editor nor an override store.
    val editor = OverrideEditor(configValues, mapOf("Checkout" to CheckoutFlags), allowOverrides = false)
    val row = editor.rows().single { it.key == "checkout.enabled" }
    assertEquals(if (expected == null) absent else CandidateStatus.PRESENT, row.candidate)
    assertEquals(if (expected == null) Source.COMBINED else Source.REMOTE, row.source)
    assertEquals((expected == true).toString(), row.text)
}

internal class OfflineConfigTest {
    @Test
    fun firstLaunchAndOfflineRestart() =
        runTest {
            val disk = Disk()
            val server = Server()
            // An optional local-only bootstrap while the host prepares the real session.
            Featured.create().use { it.checkDecision(null, CandidateStatus.DISCONNECTED) }
            open(disk, server, reuse = true).use { session ->
                session.checkDecision(null)
                assertEquals(0, server.calls)
                server.next = Confirmation(true, validUntil = 5)
                assertEquals(UpdateResult.Success, session.refresh())
                session.checkDecision(true)
                assertEquals(server.next, disk.record)
            }
            server.next = null
            for (reuse in listOf(false, true)) {
                open(disk, server, reuse).use { restarted ->
                    restarted.checkDecision(if (reuse) true else null)
                    assertIs<UpdateResult.Failure>(restarted.refresh())
                    restarted.checkDecision(if (reuse) true else null)
                    assertEquals(Confirmation(true, 5), disk.record)
                }
                open(disk, server, reuse, now = 5).use { it.checkDecision(null) }
            }
            assertEquals(3, server.calls)
        }

    @Test
    fun diskPreparationDoesNotMakeAnUnconfirmedGetterPositive() =
        runTest {
            for (reuse in listOf(false, true)) {
                val started = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                val disk = Disk(Confirmation(true, 5))
                disk.beforeRead = {
                    started.complete(Unit)
                    resume.await()
                }
                val server = Server()
                val opening = async { open(disk, server, reuse) }
                started.await()
                assertFalse(opening.isCompleted)
                Featured.create().use { it.checkDecision(null, CandidateStatus.DISCONNECTED) }
                assertEquals(0, server.calls)
                resume.complete(Unit)
                opening.await().use { session ->
                    session.checkDecision(if (reuse) true else null)
                    assertIs<UpdateResult.Failure>(session.refresh())
                    server.next = Confirmation(true, 10)
                    assertEquals(UpdateResult.Success, session.refresh())
                    session.checkDecision(true)
                    assertEquals(server.next, disk.record)
                }
            }
        }

    @Test
    fun cancelledRefreshCannotLeaveMemoryBehindACommittedWrite() =
        runTest {
            val disk = Disk()
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val requesting = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Confirmation>()
            val remote =
                OfflineConfig(disk, { true }) {
                    requesting.complete(Unit)
                    response.await()
                }
            Featured.create { provider(remote) }.use { session ->
                val first = launch { session.refresh() }
                requesting.await()
                first.cancelAndJoin()
                assertNull(disk.record)
                session.checkDecision(null)
                disk.beforeWrite = {
                    started.complete(Unit)
                    finish.await()
                }
                response.complete(Confirmation(true, 5))
                val second = launch { session.refresh() }
                started.await()
                second.cancel()
                session.checkDecision(null)
                finish.complete(Unit)
                second.join()
                assertTrue(second.isCancelled)
                assertEquals(Confirmation(true, 5), disk.record)
                session.checkDecision(true)
            }
        }

    @Test
    fun corruptOrUnavailableStorageCanRecover() =
        runTest {
            for (reuse in listOf(false, true)) {
                for (error in listOf(IllegalStateException("Unavailable"), IllegalArgumentException("Invalid snapshot"))) {
                    val disk = Disk(Confirmation(true, 5)).apply { readError = error }
                    val server = Server()
                    open(disk, server, reuse).use { session ->
                        assertEquals(error, session.initializationError)
                        session.checkDecision(null, CandidateStatus.ERROR)
                        assertIs<UpdateResult.Failure>(session.refresh())
                        session.checkDecision(null, CandidateStatus.ERROR)
                        server.next = Confirmation(false, 8)
                        assertEquals(UpdateResult.Success, session.refresh())
                        session.checkDecision(false)
                    }
                    server.next = null
                    open(disk, server, reuse).use { restarted ->
                        assertNull(restarted.initializationError)
                        restarted.checkDecision(if (reuse) false else null)
                    }
                }
            }
        }

    @Test
    fun replacementAndExplicitFalseReachTheLiveReaderAndObserver() =
        runTest {
            val disk = Disk(Confirmation(true, 5))
            val server = Server()
            open(disk, server, reuse = true).use { session ->
                val live = session.configValues
                val frozen = live.snapshot()
                live.snapshots(CheckoutFlags).map { it.isNewCheckoutEnabled() }.test {
                    assertTrue(awaitItem())
                    for (decision in listOf(null, true, false)) {
                        server.next = Confirmation(decision, 10)
                        assertEquals(UpdateResult.Success, session.refresh())
                        assertEquals(decision == true, awaitItem())
                        session.checkDecision(decision)
                        assertEquals(server.next, disk.record)
                        open(disk, Server(), reuse = true).use { it.checkDecision(decision) }
                    }
                    assertTrue(frozen.isNewCheckoutEnabled())
                    assertFalse(live.isNewCheckoutEnabled())
                }
            }
        }

    @Test
    fun failedReplacementDoesNotPublishOrLoseThePreviousValue() =
        runTest {
            val disk = Disk(Confirmation(true, 5)).apply { readOnly = true }
            val server = Server().apply { next = Confirmation(null, 10) }
            open(disk, server, reuse = true).use { session ->
                assertIs<UpdateResult.Failure>(session.refresh())
                session.checkDecision(true)
                assertEquals(Confirmation(true, 5), disk.record)
                disk.readOnly = false
                assertEquals(UpdateResult.Success, session.refresh())
                session.checkDecision(null)
                assertNull(assertNotNull(disk.record).checkout)
            }
        }
}
