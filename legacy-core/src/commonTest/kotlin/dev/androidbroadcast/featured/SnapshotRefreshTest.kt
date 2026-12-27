package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SnapshotRefreshTest {
    private val first = ConfigParam("first", false)
    private val second = ConfigParam("second", false)
    private val enabled = ConfigValue(true, ConfigValue.Source.REMOTE)
    private val fallback = ConfigValue(false, ConfigValue.Source.DEFAULT)

    private class Remote : RemoteConfigValueProvider {
        var active: Boolean? = true
        var fetched: Boolean? = null
        var fetches = 0
        var beforeReturn: suspend (String) -> Unit = {}
        var blockedKey: String? = null
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()

        override suspend fun fetch(activate: Boolean) {
            fetches++
            active = fetched
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> get(param: ConfigParam<T>): ConfigValue<T>? {
            val value = active
            if (param.key == blockedKey) {
                blockedKey = null
                started.complete(Unit)
                resume.await()
            }
            beforeReturn(param.key)
            return value?.let { ConfigValue(it as T, ConfigValue.Source.REMOTE) }
        }
    }

    @Test
    fun removalAfterFetchAndAfterClearReplacesCachedValueAndSource() =
        runTest {
            val values = ConfigValues(InMemoryConfigValueProvider(), Remote())
            values.warmUp(listOf(first))
            assertEquals(enabled, values.getValueCached(first))
            values.fetch()
            assertEquals(fallback, values.getValueCached(first))
            values.override(first, true)
            values.clearOverrides()
            assertEquals(fallback, values.getValue(first))
            assertEquals(fallback, values.getValueCached(first))
            values.override(first, true)
            values.clearOverrides()
            values.warmUp(listOf(first))
            assertEquals(fallback, values.getValueCached(first))
        }

    @Test
    fun warmUpPublishesOnceAndKeepsConcurrentOverride() =
        runTest {
            val remote = Remote()
            val values = ConfigValues(InMemoryConfigValueProvider(), remote)
            remote.blockedKey = second.key
            val warming = launch { values.warmUp(listOf(first, second)) }
            remote.started.await()
            assertEquals(fallback, values.getValueCached(first))
            assertEquals(fallback, values.getValueCached(second))
            values.override(first, false)
            remote.resume.complete(Unit)
            warming.join()
            assertEquals(ConfigValue(false, ConfigValue.Source.LOCAL), values.getValueCached(first))
            assertEquals(enabled, values.getValueCached(second))
        }

    @Test
    fun slowReadFromPreviousGenerationCannotReplaceRefreshedValue() =
        runTest {
            val remote = Remote()
            val values = ConfigValues(remoteProvider = remote)
            values.warmUp(listOf(first, second))
            remote.blockedKey = first.key
            val reading = launch { values.getValue(first) }
            remote.started.await()
            val batchStarted = CompletableDeferred<Unit>()
            val finishBatch = CompletableDeferred<Unit>()
            remote.beforeReturn = { key ->
                if (key == second.key) {
                    batchStarted.complete(Unit)
                    finishBatch.await()
                }
            }
            val fetching = launch { values.fetch() }
            batchStarted.await()
            remote.resume.complete(Unit)
            reading.join()
            finishBatch.complete(Unit)
            fetching.join()
            assertEquals(fallback, values.getValueCached(first))
            assertEquals(fallback, values.getValueCached(second))
        }

    @Test
    fun olderOverrideCannotPublishOverLaterOverrideOrReset() =
        runTest {
            for (reset in listOf(false, true)) {
                val remote = Remote().apply { active = null }
                val values = ConfigValues(InMemoryConfigValueProvider(), remote)
                remote.blockedKey = first.key
                val writing = launch { values.override(first, true) }
                remote.started.await()
                if (reset) values.resetOverride(first) else values.override(first, false)
                remote.resume.complete(Unit)
                writing.join()
                val expected = if (reset) fallback else ConfigValue(false, ConfigValue.Source.LOCAL)
                assertEquals(expected, values.getValueCached(first))
                assertEquals(expected, values.getValue(first))
            }
        }

    @Test
    fun resumingProviderSetAfterAResetKeepsTheActualStoredState() =
        runTest {
            val storage = InMemoryConfigValueProvider()
            val stored = CompletableDeferred<Unit>()
            val resumeSet = CompletableDeferred<Unit>()
            val delayed =
                object : LocalConfigValueProvider by storage {
                    override suspend fun <T : Any> set(
                        param: ConfigParam<T>,
                        value: T,
                    ) {
                        storage.set(param, value)
                        stored.complete(Unit)
                        resumeSet.await()
                    }
                }
            val values = ConfigValues(localProvider = delayed)
            val writer = launch { values.override(first, true) }
            stored.await()
            values.resetOverride(first)
            resumeSet.complete(Unit)
            writer.join()
            assertEquals(fallback, values.getValueCached(first))
            assertEquals(fallback, values.getValue(first))
        }

    @Test
    fun successfulUncontendedOverrideUsesWrittenValueWithoutReadingLocalStorage() =
        runTest {
            val storage = InMemoryConfigValueProvider()
            val errors = mutableListOf<Throwable>()
            val local =
                object : LocalConfigValueProvider by storage {
                    override suspend fun <T : Any> get(param: ConfigParam<T>): ConfigValue<T>? = error("unavailable after a successful set")
                }
            val values = ConfigValues(localProvider = local, onProviderError = errors::add)
            values.override(first, true)
            assertEquals(ConfigValue(true, ConfigValue.Source.LOCAL), values.getValueCached(first))
            assertTrue(errors.isEmpty())
        }

    @Test
    fun clearWhileResolvingAnOverrideRereadsCurrentStorage() =
        runTest {
            val remote =
                Remote().apply {
                    active = null
                    blockedKey = first.key
                }
            val values = ConfigValues(InMemoryConfigValueProvider(), remote)
            val writing = launch { values.override(first, true) }
            remote.started.await()
            values.clearOverrides()
            remote.resume.complete(Unit)
            writing.join()
            assertEquals(fallback, values.getValueCached(first))
        }

    @Test
    fun delayedSetThatActuallyWritesAfterClearPublishesItsValue() =
        runTest {
            val storage = InMemoryConfigValueProvider()
            val started = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val delayed =
                object : LocalConfigValueProvider by storage {
                    override suspend fun <T : Any> set(
                        param: ConfigParam<T>,
                        value: T,
                    ) {
                        started.complete(Unit)
                        resume.await()
                        storage.set(param, value)
                    }
                }
            val values = ConfigValues(localProvider = delayed)
            val writing = launch { values.override(first, true) }
            started.await()
            values.clearOverrides()
            resume.complete(Unit)
            writing.join()
            assertEquals(ConfigValue(true, ConfigValue.Source.LOCAL), values.getValueCached(first))
        }

    @Test
    fun cancelledWarmUpPublishesNothing() =
        runTest {
            val remote = Remote()
            val values = ConfigValues(remoteProvider = remote)
            remote.blockedKey = second.key
            val warming = launch { values.warmUp(listOf(first, second)) }
            remote.started.await()
            warming.cancelAndJoin()
            assertFailsWith<IllegalArgumentException> { values.getValue(ConfigParam(first.key, "conflict")) }
            assertEquals(fallback, values.getValueCached(first))
            assertEquals(fallback, values.getValueCached(second))
        }

    @Test
    fun sharedProviderFetchUpdatesPeerObserverAndSnapshotWithoutSecondNetworkCall() =
        runTest {
            val remote = Remote()
            val a = ConfigValues(remoteProvider = remote)
            val b = ConfigValues(remoteProvider = remote)
            b.warmUp(listOf(first))
            b.observe(first).test {
                assertEquals(enabled, awaitItem())
                a.fetch()
                b.refresh()
                assertEquals(fallback, awaitItem())
                assertEquals(fallback, b.getValueCached(first))
                assertEquals(1, remote.fetches)
                expectNoEvents()
            }
        }

    @Test
    fun incompatibleHandwrittenDescriptorsFailAtTheContainerBoundary() =
        runTest {
            val values = ConfigValues(InMemoryConfigValueProvider())
            val text = ConfigParam("shared", "", FlagScope.LOCAL)
            val number = ConfigParam("shared", 0, FlagScope.LOCAL)
            values.override(text, "seven")
            val error = assertFailsWith<IllegalArgumentException> { values.getValueCached(number) }
            assertTrue(error.message.orEmpty().contains("LOCAL:shared"))
            assertFailsWith<IllegalArgumentException> { values.override(number, 7) }
            assertFailsWith<IllegalArgumentException> { values.getValue(number) }
            assertEquals("seven", values.getValue(text).value)
            assertEquals(0, values.getValueCached(ConfigParam("shared", 0, FlagScope.REMOTE)).value)
            assertFailsWith<IllegalArgumentException> { values.warmUp(listOf(text, number)) }
            assertFailsWith<IllegalArgumentException> { values.warmUp(listOf(number)) }
            values.refresh()
            assertEquals("seven", values.getValueCached(text).value)
        }
}
