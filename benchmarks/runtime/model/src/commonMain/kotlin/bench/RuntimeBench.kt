package bench

import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.StableValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

interface Counters {
    fun allocatedBytes(): Long?

    fun heapAfterGc(): Long

    fun pssKb(): Long? = null
}

private class Remote(
    data: Map<String, String>,
) : RemoteConfig {
    override val active = MutableStateFlow<RemoteValues>(activeValues(data))

    override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
}

private class MemoryStore : OverrideStorage {
    private val map = mutableMapOf<String, String>()

    override suspend fun load(): Map<String, String> = map.toMap()

    override suspend fun set(
        key: String,
        value: String,
    ) {
        map[key] = value
    }

    override suspend fun remove(key: String) {
        map.remove(key)
    }

    override suspend fun clear() = map.clear()
}

private const val WARMUP = 8
private const val ROUNDS = 7
private const val READS = 100_000

@Volatile private var sink: Any? = null

// Invoke a suspend lambda once per batch. Inline just the loop so primitive reads
// do not pay for a boxed call to a suspend function on every iteration.
private suspend inline fun sum(
    count: Int,
    action: (Int) -> Int,
): Long {
    var total = 0L
    repeat(count) { total += action(it) }
    return total
}

class RuntimeBench(
    private val counters: Counters,
) {
    private val rows = mutableListOf<String>()

    private suspend fun measure(
        name: String,
        count: Int,
        expected: Long,
        first: Boolean = false,
        after: () -> Unit = {},
        block: suspend (Int) -> Long,
    ) {
        repeat(if (first) 1 else WARMUP + ROUNDS) { round ->
            val startBytes = counters.allocatedBytes()
            val start = TimeSource.Monotonic.markNow()
            val checksum = block(count)
            val ns = start.elapsedNow().inWholeNanoseconds
            val endBytes = counters.allocatedBytes()
            after()
            check(checksum == expected) { "$name returned $checksum, expected $expected" }
            if (first || round >= WARMUP) {
                val bytes = if (startBytes != null && endBytes != null) (endBytes - startBytes).toString() else ""
                rows += "$name,${if (first) 0 else round - WARMUP},$count,$ns,$bytes,$checksum,,"
            }
        }
    }

    private fun memory(
        label: String,
        count: Int = 1,
    ) {
        val heap = counters.heapAfterGc()
        rows += "$label,0,$count,,,,$heap,${counters.pssKb() ?: ""}"
    }

    suspend fun run(): List<String> {
        val data = (0 until FLAG_COUNT).associate { "k$it" to (1000 + it).toString() }.toMutableMap()
        data["k3"] = "true"
        data["k4"] = "checkout"
        data["k5"] = "9000000000"
        data["k6"] = "1.25"
        data["k7"] = "2147483648"
        data["k8"] = "true"
        val remote = Remote(data)
        TimeSource.Monotonic
            .markNow()
            .elapsedNow()
            .inWholeNanoseconds
        memory("heapBaseline")
        lateinit var session: Featured
        measure("firstCreate", 1, 1, first = true) {
            session = Featured.create { provider(remote) }
            1
        }
        val values = session.configValues
        measure("firstGetter", 1, 1000, first = true) { values.getNumber().toLong() }
        memory("heapOpen")
        check(!values.isLockedEnabled() && values.inspect(Flags.locked).source == Source.FORCED)
        check(values.inspect(Flags.number).source == Source.REMOTE)
        reads(values, data)
        lifecycle(values, remote, data)
        observers(values, remote, data)
        overrides(remote)
        session.close()
        sink = null
        memory("heapBeforeCopies")
        val copies = 100_000 / FLAG_COUNT
        val maps = List(copies) { activeValues(data) }
        sink = maps
        memory("heapWithCopies", copies)
        check(maps.last()["k0"] == "1000")
        sink = null
        return rows.map { "$FLAG_COUNT,$it" }
    }

    private suspend fun reads(
        values: ConfigValues,
        data: Map<String, String>,
    ) {
        val params = rotatingParams()
        val keys = params.map { it.key }.toTypedArray()
        val raw = IntArray(keys.size) { data.getValue(keys[it]).toInt() }
        val expected = sum(READS) { raw[it % raw.size] }
        val frozen = values.snapshot()
        val group = values.snapshot(Flags)
        measure("rawInt", READS, expected) { c -> sum(c) { raw[it % raw.size] } }
        measure("rawMapInt", READS, expected) { c -> sum(c) { data.getValue(keys[it % keys.size]).toInt() } }
        measure("remoteInt", READS, expected) { c -> sum(c) { values[params[it % params.size]] } }
        measure("snapshotInt", READS, expected) { c -> sum(c) { frozen[params[it % params.size]] } }
        measure("local", READS, READS * 1001L) { c -> sum(c) { values[Flags.local] } }
        measure("missing", READS, -READS.toLong()) { c -> sum(c) { values[Flags.missing] } }
        measure("invalidInt", READS, READS * -2L) { c -> sum(c) { values[Flags.invalid] } }
        measure("forced", READS, READS.toLong()) { c -> sum(c) { if (values[Flags.locked]) 0 else 1 } }
        measure("getter", READS, READS * 1000L) { c -> sum(c) { values.getNumber() } }
        measure("groupInt", READS, READS * 1000L) { c -> sum(c) { group.number } }
        measure("inspect", READS, READS * 1000L) { c ->
            sum(c) {
                val result = values.inspect(Flags.number)
                if (result.source == Source.REMOTE) result.value else 0
            }
        }
        measure("remoteBoolean", READS, READS.toLong()) { c -> sum(c) { if (values[Flags.toggle]) 1 else 0 } }
        measure("remoteString", READS, READS * 8L) { c -> sum(c) { values[Flags.title].length } }
        measure("remoteLong", READS, READS.toLong()) { c -> sum(c) { if (values[Flags.delayMs] == 9000000000L) 1 else 0 } }
        measure("remoteDouble", READS, READS.toLong()) { c -> sum(c) { if (values[Flags.ratio] == 1.25) 1 else 0 } }
    }

    private suspend fun lifecycle(
        values: ConfigValues,
        remote: Remote,
        data: Map<String, String>,
    ) {
        val sessions = arrayOfNulls<Featured>(2000)
        measure("create", sessions.size, sessions.size.toLong(), after = {
            sessions.forEach { checkNotNull(it).close() }
            sessions.fill(null)
        }) { c ->
            sum(c) {
                sessions[it] = Featured.create { provider(remote) }
                1
            }
        }
        measure("createClose", 5000, 5000) { c ->
            sum(c) {
                val session = Featured.create { provider(remote) }
                sink = session
                session.close()
                1
            }
        }
        measure("snapshot", 20_000, 20_000) { c ->
            sum(c) {
                sink = values.snapshot()
                1
            }
        }
        measure("groupSnapshot", 20_000, 20_000) { c ->
            sum(c) {
                sink = values.snapshot(Flags)
                1
            }
        }
        val count = 100_000 / FLAG_COUNT
        measure("rawMapCopy", count, count.toLong()) { c ->
            sum(c) {
                sink = data.toMap()
                1
            }
        }
        measure("copyMap", count, count.toLong()) { c ->
            sum(c) {
                sink = activeValues(data)
                1
            }
        }
        measure("publishMap", count, count.toLong()) { c ->
            sum(c) {
                remote.active.value = activeValues(data)
                1
            }
        }
    }

    private suspend fun overrides(remote: Remote) {
        val shared = FeaturedOverrides(MemoryStore())
        Featured
            .create {
                provider(remote)
                overrides(shared)
            }.use { session ->
                val values = session.configValues
                values.override(Flags.number, 700)
                measure("overrideRead", READS, READS * 700L) { c -> sum(c) { values[Flags.number] } }
                values.resetOverride(Flags.number)
                measure("setReset", 1000, 1000) { c ->
                    sum(c) {
                        values.override(Flags.number, 700 + it)
                        values.resetOverride(Flags.number)
                        1
                    }
                }
                check(values.inspect(Flags.number).source == Source.REMOTE)
            }
    }

    private suspend fun observers(
        values: ConfigValues,
        remote: Remote,
        data: Map<String, String>,
    ) {
        measure("observeFirst", 500, 500_000) { c -> sum(c) { values.observe(Flags.number).first() } }
        val a = activeValues(data)
        val b = activeValues(data + ("k0" to "1001"))
        for (count in listOf(1, FLAG_COUNT)) {
            val raw = MutableStateFlow(1000)
            val suffix = if (count == 1) "1" else "N"
            fanOut("rawFan$suffix", count, raw) { raw.value = it }
            fanOut("observeFan$suffix", count, values.observe(Flags.number)) { number ->
                val next = if (number == 1000) a else b
                remote.active.value = StableValues { key -> next[key] }
            }
        }
        // Changing only the final field exercises the full group comparison.
        val last = rotatingParams().last()
        val old = activeValues(data + (last.key to "1000"))
        val next = activeValues(data + (last.key to "1001"))
        remote.active.value = old
        val snapshots = values.snapshots(Flags).map { it.inspect(last).value }
        fanOut("lastFieldUpdate", 1, snapshots, work = FLAG_COUNT) { number ->
            val source = if (number == 1000) old else next
            remote.active.value = StableValues { key -> source[key] }
        }
    }

    // All collectors share the runner's event loop. Wait for every subscriber on
    // every version, otherwise StateFlow conflation could make lost work look fast.
    private suspend fun fanOut(
        name: String,
        count: Int,
        flow: Flow<Int>,
        work: Int = count,
        publish: (Int) -> Unit,
    ) = coroutineScope {
        val done = Channel<Unit>(1)
        var remaining = count
        val jobs =
            List(count) {
                launch {
                    var expected = 1000
                    flow.collect { value ->
                        check(value == expected)
                        expected = 2001 - expected
                        if (--remaining == 0) {
                            remaining = count
                            check(done.trySend(Unit).isSuccess)
                        }
                    }
                }
            }
        done.receive()
        val updates = 2 * (1000 / work).coerceIn(3, 250)
        measure(name, updates, updates.toLong() * count) { c ->
            sum(c) {
                publish(if (it % 2 == 0) 1001 else 1000)
                done.receive()
                count
            }
        }
        jobs.forEach { it.cancel() }
        jobs.joinAll()
    }
}
