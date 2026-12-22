@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

import com.sun.management.ThreadMXBean
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory

class Provider(
    val n: Int,
) : RemoteConfig {
    val map = (0 until n).associate { "k$it" to (1000 + it).toString() }
    override val active = MutableStateFlow<RemoteValues>(activeValues(map))
    var fail = false

    override suspend fun initialize() {
        if (fail) error("init")
    }

    override suspend fun refresh(): UpdateResult {
        active.value = activeValues(emptyMap())
        return UpdateResult.Success
    }
}

@Volatile var sink = 0L

@Volatile var last: Any? = null
val mem = ManagementFactory.getThreadMXBean() as ThreadMXBean
val thread = Thread.currentThread().id

suspend inline fun measure(
    n: Int,
    op: String,
    count: Int,
    action: (Int) -> Int,
) {
    repeat(12) { round ->
        var x = 0L
        val before = mem.getThreadAllocatedBytes(thread)
        val start = System.nanoTime()
        repeat(count) { x += action(it) }
        val dt = System.nanoTime() - start
        val alloc = mem.getThreadAllocatedBytes(thread) - before
        sink = x
        if (round >= 5) println("$n,$op,$round,$count,${dt.toDouble() / count},${alloc.toDouble() / count},$x")
    }
}

fun main() =
    runBlocking {
        val p = Provider(1)
        p.fail = true
        val a = Featured.create { provider(p) }
        p.fail = false
        val b = Featured.create { provider(p) }
        val param = generatedParam("k0", 0, remote = "k0")
        b.refresh()
        System.err.println("Shared A=" + a.configValues.inspect(param) + " B=" + b.configValues.inspect(param))
        a.close()
        b.close()
        println("n,op,round,count,ns,bytes,checksum")
        for (n in listOf(100, 100) + listOf(10, 50, 100, 1000).shuffled(kotlin.random.Random(System.getProperty("seed").toInt()))) {
            val r = Provider(n)
            val params = Array(n) { generatedParam("k$it", 0, remote = "k$it") }
            val locals = Array(n) { generatedParam("l$it", 1000 + it) }
            val f = Featured.create { provider(r) }
            val v = f.configValues
            val s = v.snapshot()
            check(v[params.last()] == 999 + n)
            measure(n, "local", 200000) { v[locals[it % n]] }
            measure(n, "remoteInt", 200000) { v[params[it % n]] }
            measure(n, "snapshotInt", 200000) { s[params[it % n]] }
            measure(n, "snapshot", 50000) {
                last = v.snapshot()
                1
            }
            measure(n, "createClose", 10000) {
                val u = Featured.create { provider(r) }
                last = u
                u.close()
                1
            }
            measure(n, "copyMap", 100000 / n) {
                last = activeValues(r.map)
                1
            }
            f.close()
        }
    }
