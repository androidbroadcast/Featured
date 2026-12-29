package bench

import bench.tracing.ReadTrace
import bench.tracing.ReadTrace.Kind
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.TimeSource

interface Counters {
    fun allocatedBytes(): Long?

    fun heapAfterGc(): Long

    fun pssKb(): Long? = null
}

/** Uses the #377 launchers, generated model, measuring counters and batch layout. */
class RuntimeBench(
    private val counters: Counters,
) {
    private val rows = mutableListOf<String>()

    private inline fun measure(
        name: String,
        after: () -> Unit = {},
        operation: () -> Int,
    ) {
        val reads = 100_000
        repeat(15) { round ->
            val startBytes = counters.allocatedBytes()
            val start = TimeSource.Monotonic.markNow()
            var checksum = 0L
            repeat(reads) { checksum += operation() }
            val nanos = start.elapsedNow().inWholeNanoseconds
            val endBytes = counters.allocatedBytes()
            check(checksum == 1000L * reads)
            after()
            if (round >= 8) {
                val bytes = if (startBytes != null && endBytes != null) (endBytes - startBytes).toString() else ""
                rows += "$FLAG_COUNT,$name,${round - 8},$reads,$nanos,$bytes,$checksum,,"
            }
        }
    }

    suspend fun run(): List<String> {
        val data = (0 until FLAG_COUNT).associate { "k$it" to (1000 + it).toString() }
        val remote =
            object : RemoteConfig {
                override val active = MutableStateFlow<RemoteValues>(activeValues(data))

                override suspend fun refresh(): UpdateResult = error("No commands")
            }
        Featured.create { provider(remote) }.use { session ->
            val values = session.configValues
            val snapshot = values.snapshot()
            val group = values.snapshot(Flags)
            val key = Flags.number.key
            measure("getter") { values.getNumber() }
            measure("snapshotGetter") { snapshot.getNumber() }
            val counter = ReadTrace()
            val sampled = ReadTrace(sampleEvery = 100)

            fun verify(
                trace: ReadTrace,
                kind: Kind,
            ) {
                check(trace.count(key, kind) == 100_000L && trace.dropped == 0L)
                check(trace.sites.size == if (trace === sampled) 8 else 0)
                trace.clear()
            }
            measure("counter", { verify(counter, Kind.Live) }) { counter.read(key, Kind.Live) { values.getNumber() } }
            measure("sample1in100", { verify(sampled, Kind.Live) }) { sampled.read(key, Kind.Live) { values.getNumber() } }
            measure("snapshotCounter", { verify(counter, Kind.Snapshot) }) { counter.read(key, Kind.Snapshot) { snapshot.getNumber() } }
            measure(
                "snapshotSample1in100",
                { verify(sampled, Kind.Snapshot) },
            ) { sampled.read(key, Kind.Snapshot) { snapshot.getNumber() } }
            check(counter.read(key, Kind.Group) { group.number } == 1000)
            check(counter.count(key, Kind.Group) == 1L)
        }
        return rows
    }
}
