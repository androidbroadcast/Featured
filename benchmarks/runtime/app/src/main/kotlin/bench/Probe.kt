package bench

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Debug
import kotlinx.coroutines.runBlocking

private class AndroidCounters : Counters {
    override fun allocatedBytes(): Long? = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()

    override fun heapAfterGc(): Long {
        System.gc()
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }

    override fun pssKb(): Long = Debug.getPss()
}

class Probe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        try {
            check(targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0)
            val rows = runBlocking { RuntimeBench(AndroidCounters()).run() }
            finish(
                Activity.RESULT_OK,
                Bundle().apply {
                    putString("stream", rows.joinToString("\n", prefix = "\n", postfix = "\n") { "ROW:$it" })
                },
            )
        } catch (failure: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", failure.stackTraceToString()) })
        }
    }
}
