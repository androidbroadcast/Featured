package dev.androidbroadcast.featured.debugui

import com.sun.management.ThreadMXBean
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FlagScope
import dev.androidbroadcast.featured.InMemoryConfigValueProvider
import dev.androidbroadcast.featured.LocalConfigValueProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class InspectorBaselineTest {
    @Test
    fun measureRegistrySizes() =
        runTest {
            val allocations = ManagementFactory.getPlatformMXBean(ThreadMXBean::class.java)
            for (size in listOf(100, 1000)) {
                val params = List(size) { ConfigParam("flag_$it", 0, FlagScope.LOCAL) }
                repeat(6) { iteration ->
                    val storage = InMemoryConfigValueProvider()
                    var reads = 0
                    val provider =
                        object : LocalConfigValueProvider by storage {
                            override suspend fun <T : Any> get(param: ConfigParam<T>): ConfigValue<T>? {
                                reads++
                                return storage.get(param)
                            }
                        }
                    params.forEach { storage.set(it, 1) }
                    val values = ConfigValues(localProvider = provider)

                    fun bytes() = allocations?.getThreadAllocatedBytes(Thread.currentThread().id) ?: -1L

                    suspend fun measure(
                        phase: String,
                        work: suspend () -> Unit,
                    ) {
                        val before = bytes()
                        val startReads = reads
                        val start = System.nanoTime()
                        work()
                        val nanos = System.nanoTime() - start
                        println("baseline,$size,$iteration,$phase,$nanos,${reads - startReads},${bytes() - before}")
                    }
                    measure("warm") { values.warmUp(params) }
                    var rows = emptyMap<String, DebugFlagItem<*>>()
                    val inspector =
                        backgroundScope.launch {
                            collectInspectorItems(values, params, { throw it }, {}) { rows = it }
                        }
                    measure("init") { runCurrent() }
                    assertEquals(size, rows.size)
                    measure("update") {
                        values.override(params.first(), 2)
                        runCurrent()
                    }
                    assertEquals(2, rows.getValue("LOCAL:flag_0").currentValue)
                    assertEquals(ConfigValue.Source.LOCAL, rows.getValue("LOCAL:flag_0").source)
                    inspector.cancelAndJoin()
                }
            }
        }
}
