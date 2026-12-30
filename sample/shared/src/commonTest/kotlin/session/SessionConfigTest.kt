package dev.androidbroadcast.featured.sample.session

import app.cash.turbine.test
import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.checkout.checkoutTitle
import dev.androidbroadcast.featured.sample.checkout.getMaxItems
import dev.androidbroadcast.featured.sample.checkout.getTimeout
import dev.androidbroadcast.featured.sample.checkout.isNewCheckoutEnabled
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val application = mapOf("checkout_enabled" to "false", "size" to "12", "timeout" to "99")
private val fallback = Decisions(false, 12)
private val a = StoredSession("login-a", Decisions(true, 21))
private val b = StoredSession("login-b", Decisions(true, 32))

private class Gate {
    val entered = CompletableDeferred<Unit>()
    val resume = CompletableDeferred<Unit>()

    suspend fun block() {
        entered.complete(Unit)
        resume.await()
    }
}

private class Disk(
    var record: StoredSession? = a,
) : SessionStore {
    var write: Gate? = null
    var readOnly = false
    val commits = mutableListOf<StoredSession?>()

    override suspend fun read(): StoredSession? = record

    override suspend fun replace(record: StoredSession) {
        write?.block()
        check(!readOnly) { "Write failed" }
        this.record = record
        commits.add(record)
    }

    override suspend fun remove(login: String) {
        if (record?.login == login) {
            check(!readOnly) { "Removal failed" }
            record = null
            commits.add(null)
        }
    }
}

private class QaStorage : OverrideStorage {
    private val values = mutableMapOf<String, String>()

    override suspend fun load(): Map<String, String> = values.toMap()

    override suspend fun set(
        key: String,
        value: String,
    ) {
        values[key] = value
    }

    override suspend fun remove(key: String) {
        values.remove(key)
    }

    override suspend fun clear() = values.clear()
}

private fun ConfigReader.decisions() = Decisions(isNewCheckoutEnabled(), getMaxItems())

private suspend fun open(
    remote: SessionConfig,
    qa: FeaturedOverrides? = null,
) = Featured.create {
    provider(remote)
    if (qa != null) overrides(qa)
}

private suspend fun restart(
    disk: Disk,
    login: String?,
    expected: Decisions,
) {
    val remote = SessionConfig(application, login, disk) { error("Offline") }
    open(remote).use { session ->
        assertEquals(expected, session.configValues.decisions())
        assertEquals(99L, session.configValues.getTimeout())
        if (login != null) assertIs<UpdateResult.Failure>(session.refresh())
        assertEquals(expected, session.configValues.decisions())
    }
}

internal class SessionConfigTest {
    @Test
    fun lateResponseCannotReplaceTheNextLoginOrItsStoredCopy() =
        runTest {
            val disk = Disk()
            val old = Gate()
            val remote =
                SessionConfig(application, a.login, disk) { owner ->
                    if (owner == a.login) {
                        old.block()
                        Decisions(false, 50)
                    } else {
                        check(owner == b.login)
                        b.decisions
                    }
                }
            val qa = FeaturedOverrides(QaStorage())
            open(remote, qa).use { first ->
                open(remote, qa).use { second ->
                    val live = first.configValues
                    val peer = second.configValues
                    live.override(CheckoutFlags.title, "QA")
                    val frozen = peer.snapshot()
                    peer.snapshots(CheckoutFlags).map { it.decisions() }.test {
                        assertEquals(a.decisions, awaitItem())
                        val inFlight = async { first.refresh() }
                        old.entered.await()
                        remote.reset(a.login)
                        assertNull(disk.record)
                        assertEquals(fallback, live.decisions())
                        assertEquals(fallback, awaitItem())
                        assertEquals("QA", peer.checkoutTitle())
                        assertEquals(99L, live.getTimeout())
                        remote.start(b.login)
                        assertEquals(fallback, peer.decisions())
                        assertEquals(UpdateResult.Success, second.refresh())
                        assertEquals(b.decisions, awaitItem())
                        old.resume.complete(Unit)
                        assertEquals(UpdateResult.NoChanges, inFlight.await())
                        assertEquals(listOf(null, b), disk.commits)
                        assertEquals(b, disk.record)
                        assertEquals(b.decisions, live.decisions())
                        assertEquals(b.decisions, peer.decisions())
                        assertEquals(a.decisions, frozen.decisions())
                        assertEquals("QA", peer.checkoutTitle())
                        expectNoEvents()
                    }
                }
            }
            restart(disk, b.login, b.decisions)
            restart(disk, "another-login", fallback)
        }

    @Test
    fun staleCacheReadIsRejectedEvenWhenItCompletesAfterTheReset() =
        runTest {
            val disk = Disk()
            val read = Gate()
            val remote =
                SessionConfig(application, a.login, disk) {
                    val cached = checkNotNull(disk.read())
                    read.block()
                    cached.decisions
                }
            open(remote).use { session ->
                val old = async { session.refresh() }
                read.entered.await()
                remote.reset(a.login)
                read.resume.complete(Unit)
                assertEquals(UpdateResult.NoChanges, old.await())
                assertEquals(UpdateResult.NoChanges, session.refresh())
                assertEquals(fallback, session.configValues.decisions())
                assertNull(disk.record)
                assertEquals(1, disk.commits.size)
            }
        }

    @Test
    fun cancelledResetWaitsForAnOverlappingCommitThenClearsIt() =
        runTest {
            val gate = Gate()
            val disk = Disk().apply { write = gate }
            val replacement = Decisions(true, 75)
            val remote = SessionConfig(application, a.login, disk) { replacement }
            open(remote).use { session ->
                val commit = async { session.refresh() }
                gate.entered.await()
                val logout = launch(start = CoroutineStart.UNDISPATCHED) { remote.reset(a.login) }
                logout.cancel()
                assertFalse(logout.isCompleted)
                assertEquals(a.decisions, session.configValues.decisions())
                gate.resume.complete(Unit)
                assertEquals(UpdateResult.Success, commit.await())
                logout.join()
                assertTrue(logout.isCancelled)
                assertEquals(listOf(StoredSession(a.login, replacement), null), disk.commits)
                assertEquals(fallback, session.configValues.decisions())
                assertNull(disk.record)
            }
            restart(disk, null, fallback)
        }

    @Test
    fun failedDeletionIsVisibleButCannotRestoreARevokedLogin() =
        runTest {
            val disk = Disk().apply { readOnly = true }
            val remote = SessionConfig(application, a.login, disk) { b.decisions }
            open(remote).use { session ->
                assertIs<UpdateResult.Failure>(session.refresh())
                assertEquals(a.decisions, session.configValues.decisions())
                assertFailsWith<IllegalStateException> { remote.reset(a.login) }
                assertEquals(fallback, session.configValues.decisions())
                assertEquals(a, disk.record)
                restart(disk, null, fallback)
                restart(disk, b.login, fallback)
                disk.readOnly = false
                remote.start(b.login)
                assertEquals(UpdateResult.Success, session.refresh())
                remote.reset(a.login)
                assertEquals(b, disk.record)
                assertEquals(b.decisions, session.configValues.decisions())
            }
            restart(disk, b.login, b.decisions)
        }

    @Test
    fun newerRequestInvalidatesAnOlderOneWithinTheSameLogin() =
        runTest {
            val gate = Gate()
            val disk = Disk()
            var calls = 0
            val remote =
                SessionConfig(application, a.login, disk) {
                    if (++calls == 1) {
                        gate.block()
                        a.decisions
                    } else {
                        Decisions(null, 37)
                    }
                }
            open(remote).use { session ->
                val slow = async { session.refresh() }
                gate.entered.await()
                assertEquals(UpdateResult.Success, session.refresh())
                gate.resume.complete(Unit)
                assertEquals(UpdateResult.NoChanges, slow.await())
                assertEquals(Decisions(false, 37), session.configValues.decisions())
                assertEquals(StoredSession(a.login, Decisions(null, 37)), disk.record)
            }
        }
}
