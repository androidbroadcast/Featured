package bench

import com.sun.management.ThreadMXBean
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory

private class JvmCounters : Counters {
    private val threads = ManagementFactory.getThreadMXBean() as? ThreadMXBean
    private val runner = Thread.currentThread()

    override fun allocatedBytes(): Long? =
        threads
            ?.takeIf { it.isThreadAllocatedMemorySupported && it.isThreadAllocatedMemoryEnabled }
            ?.getThreadAllocatedBytes(runner.id)
            ?.takeIf { it >= 0 }

    override fun heapAfterGc(): Long {
        System.gc()
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }
}

fun main() {
    val result = runBlocking { RuntimeBench(JvmCounters()).run() }
    result.forEach { println("ROW:$it") }
}
