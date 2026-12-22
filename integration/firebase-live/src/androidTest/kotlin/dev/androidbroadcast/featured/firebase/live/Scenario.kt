package dev.androidbroadcast.featured.firebase.live

import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Count adapter collections. The adapter's finally block runs before onCompletion. */
private class Tracked(
    private val delegate: RemoteConfig,
) : RemoteConfig by delegate {
    val collections = MutableStateFlow(0)
    override val updates =
        delegate.updates
            .onStart { collections.update { it + 1 } }
            .onCompletion { collections.update { it - 1 } }
}

private class Subscriber(
    scope: CoroutineScope,
    private val session: Featured,
) {
    private val pending = Channel<PendingUpdate>(Channel.UNLIMITED)
    private val collector = scope.launch { session.updates.collect { pending.send(it) } }

    suspend fun expect(version: Version) {
        val keys = checkNotNull(pending.receive().keys)
        val all = Version.A.parameters.keys
        check(keys.intersect(all) == if (version == Version.B) all else setOf(MARKER))
    }

    suspend fun close() {
        session.close()
        withTimeout(10_000) { collector.join() }
        check(!collector.isCancelled && pending.tryReceive().isFailure)
    }
}

private fun UpdateResult.requireSuccess() {
    if (this is UpdateResult.Failure) throw cause
    check(this == UpdateResult.Success)
}

internal suspend fun Probe.exercise(
    remote: RemoteConfig,
    publish: suspend (Version) -> Unit,
) = coroutineScope {
    report(if (live) "initializing Firebase" else "REHEARSAL using local cache without Installations or real listeners")
    sdk.setDefaultsAsync(mapOf(LIMIT to 99L)).await()
    val tracked = Tracked(remote)
    openSession(tracked).use { first ->
        val values = first.configValues
        check(sdk.info.lastFetchStatus == FirebaseRemoteConfig.LAST_FETCH_STATUS_NO_FETCH_YET)
        report("first " + Version.LOCAL.verify(values, sdk))
        val local = values.snapshot()
        val beforeFetch = remote.active.value
        report(if (live) "fetch A" else "REHEARSAL staging A")
        withTimeout(60_000) { first.fetch().requireSuccess() }
        if (live) {
            val info = sdk.info
            check(info.lastFetchStatus == FirebaseRemoteConfig.LAST_FETCH_STATUS_SUCCESS && info.fetchTimeMillis > 0)
            report("SDK fetch SUCCESS fetchTimeMillis=${info.fetchTimeMillis}")
        }
        check(remote.active.value === beforeFetch)
        report("fetched, inactive " + Version.LOCAL.verify(values, sdk))
        first.activate().requireSuccess()
        report("activated A " + Version.A.verify(values, sdk))
        val a = values.snapshot()

        openSession(tracked).use { second ->
            Version.A.verify(second.configValues, sdk)
            val one = Subscriber(this, first)
            val two = Subscriber(this, second)
            withTimeout(10_000) { tracked.collections.first { it == 2 } }
            val beforeB = remote.active.value
            publish(Version.B)
            withTimeout(240_000) {
                one.expect(Version.B)
                two.expect(Version.B)
            }
            check(beforeB === remote.active.value)
            Version.A.verify(values, sdk)
            Version.A.verify(second.configValues)
            report("pending B on both (stage, limit, zero, title), A still active")
            first.activate().requireSuccess()
            Version.B.verify(second.configValues)
            report("activated B " + Version.B.verify(values, sdk))
            val b = values.snapshot()
            Version.LOCAL.verify(local)
            Version.A.verify(a)

            one.close()
            check(tracked.collections.value == 1)
            report("first stream completed, one adapter collection remains")
            val beforeC = remote.active.value
            publish(Version.C)
            withTimeout(240_000) { two.expect(Version.C) }
            check(beforeC === remote.active.value)
            Version.B.verify(second.configValues, sdk)
            report("pending C on second (stage), B still active")
            second.activate().requireSuccess()
            report("activated C " + Version.C.verify(second.configValues, sdk))
            two.close()
            check(tracked.collections.value == 0)
            Version.LOCAL.verify(local)
            Version.A.verify(a)
            Version.B.verify(b)
            report("both streams completed, snapshots LOCAL/A/B preserved after close")
        }
    }
}
