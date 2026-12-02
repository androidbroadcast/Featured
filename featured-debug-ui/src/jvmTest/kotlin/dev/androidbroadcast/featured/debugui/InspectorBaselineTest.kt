package dev.androidbroadcast.featured.debugui

import com.sun.management.ThreadMXBean
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FlagScope
import dev.androidbroadcast.featured.LocalConfigValueProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class InspectorBaselineTest {
    // Single-threaded benchmark fixture. All value lookups, including observe's initial
    // read and its read after a key change, pass through the same counted map access.
    private class MeasuredStorage : LocalConfigValueProvider {
        private val values = mutableMapOf<String, Any>()
        private val changedKeys = MutableSharedFlow<String>(extraBufferCapacity = Int.MAX_VALUE)
        var reads = 0
            private set

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> get(param: ConfigParam<T>): ConfigValue<T>? {
            reads++
            return values[param.localStorageKey()]?.let { ConfigValue(it as T, ConfigValue.Source.LOCAL) }
        }

        override suspend fun <T : Any> set(
            param: ConfigParam<T>,
            value: T,
        ) {
            val key = param.localStorageKey()
            values[key] = value
            changedKeys.emit(key)
        }

        override suspend fun <T : Any> resetOverride(param: ConfigParam<T>) {
            val key = param.localStorageKey()
            values.remove(key)
            changedKeys.emit(key)
        }

        override suspend fun clear() {
            val keys = values.keys.toList()
            values.clear()
            for (key in keys) changedKeys.emit(key)
        }

        override fun <T : Any> observe(param: ConfigParam<T>): Flow<ConfigValue<T>> {
            val key = param.localStorageKey()
            return changedKeys.filter { it == key }.onStart { emit(key) }.map {
                get(param) ?: ConfigValue(param.defaultValue, ConfigValue.Source.DEFAULT)
            }
        }
    }

    @Test
    fun counterIncludesInitialAndChangeTriggeredStorageReads() =
        runTest {
            val storage = MeasuredStorage()
            val param = ConfigParam("measured", 0)
            val observations = mutableListOf<ConfigValue<Int>>()
            val job = launch { storage.observe(param).take(2).toList(observations) }
            runCurrent()
            assertEquals(1, storage.reads)
            storage.set(ConfigParam("other", 0), 1)
            runCurrent()
            assertEquals(1, storage.reads)
            storage.set(param, 2)
            job.join()
            assertEquals(2, storage.reads)
            assertEquals(listOf(ConfigValue(0, ConfigValue.Source.DEFAULT), ConfigValue(2, ConfigValue.Source.LOCAL)), observations)
        }

    @Test
    fun measureRegistrySizes() =
        runTest {
            val allocations = ManagementFactory.getPlatformMXBean(ThreadMXBean::class.java)
            for (size in listOf(100, 1000)) {
                val params = List(size) { ConfigParam("flag_$it", 0, FlagScope.LOCAL) }
                repeat(6) { iteration ->
                    val storage = MeasuredStorage()
                    params.forEach { storage.set(it, 1) }
                    val values = ConfigValues(localProvider = storage)

                    fun bytes() = allocations?.getThreadAllocatedBytes(Thread.currentThread().id) ?: -1L

                    suspend fun measure(
                        phase: String,
                        work: suspend () -> Unit,
                    ) {
                        val before = bytes()
                        val startReads = storage.reads
                        val start = System.nanoTime()
                        work()
                        val nanos = System.nanoTime() - start
                        println("baseline,$size,$iteration,$phase,$nanos,${storage.reads - startReads},${bytes() - before}")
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
