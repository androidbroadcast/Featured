@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.testing

import app.cash.turbine.test
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class SessionTest {
    private val checkout = generatedParam("checkout", true, remote = "on", policy = Policy.RemoteRequired)
    private val limit = generatedParam("limit", 20, 40, "size")
    private val pin = generatedParam("pin", true, fixed = false)
    private val group = object : ConfigGroup<Pair<Boolean, Int>>({ it[checkout] to it[limit] }, { listOf(checkout, limit) }) {}

    @Test
    fun flagReferencesSupportSeedingAndResetButRespectForce() =
        runTest {
            val flag = FeatureFlag(checkout)
            val locked = FeatureFlag(pin)
            assertTrue(testConfigValues { set(flag, true) }[checkout])
            assertFailsWith<IllegalArgumentException> { testConfigValues { set(locked, true) } }
            TestSession.create { remote { put("on", "true") } }.use { session ->
                val values = session.featured.configValues
                session.set(flag, false)
                assertFalse(values[checkout])
                val captured = values.snapshot()
                session.reset(flag)
                assertTrue(values[checkout])
                assertFalse(captured[checkout])
                assertFailsWith<IllegalArgumentException> { session.set(locked, true) }
                assertFailsWith<IllegalArgumentException> { session.reset(locked) }
            }
        }

    @Test
    fun u01ToU04() =
        runTest {
            val long = generatedParam("timeout", 0L)
            val factor = generatedParam("factor", 1.0)
            val title = generatedParam("title", "Pay")
            val enabled =
                testConfigValues {
                    set(checkout, true)
                    set(limit, 0)
                    set(long, Long.MAX_VALUE)
                    set(factor, 0.5)
                    set(title, "")
                }
            val disabled = testConfigValues { set(checkout, false) }
            val local = testConfigValues()
            assertTrue(enabled[checkout])
            assertEquals(0, enabled[limit])
            assertEquals(Long.MAX_VALUE, enabled[long])
            assertEquals(0.5, enabled[factor])
            assertEquals("", enabled[title])
            assertEquals(Source.OVERRIDE, disabled.inspect(checkout).source)
            assertFalse(disabled[checkout])
            assertFalse(local[checkout])
            assertEquals(40, local[limit])
            assertFalse(local[pin])
            assertEquals(true to 0, enabled.snapshot(group))
            assertContains(assertFailsWith<IllegalArgumentException> { testConfigValues { set(pin, false) } }.message.orEmpty(), "pin")
        }

    @Test
    fun a01ToA05AndA09() =
        runTest {
            val original = mutableMapOf("size" to "20")
            val remote = TestRemoteConfig(original)
            original.clear()
            val app = Featured.create { provider(remote) }
            val values = app.configValues
            val before = values.snapshot()
            assertEquals(20, values[limit])
            values.snapshots(group).test {
                assertEquals(false to 20, awaitItem())
                assertEquals(0, remote.fetchCount + remote.activateCount + remote.refreshCount)
                assertEquals(UpdateResult.NoChanges, app.activate())
                assertEquals(UpdateResult.Success, app.fetch())
                val response = mutableMapOf("size" to "42", "on" to "true")
                remote.respondWith(response)
                response.clear()
                assertEquals(UpdateResult.Success, app.fetch())
                remote.respondWith(mapOf("size" to "70"))
                val failure = IllegalStateException("test")
                remote.failNextRefresh(failure)
                assertEquals(UpdateResult.Failure(failure), app.refresh())
                assertEquals(20, values[limit])
                assertEquals(UpdateResult.Success, app.activate())
                assertEquals(true to 42, awaitItem())
                assertEquals(20, before[limit])
                remote.failNextRefresh(failure)
                assertEquals(UpdateResult.Failure(failure), app.refresh())
                assertEquals(42, values[limit])
                assertEquals(UpdateResult.Success, app.refresh())
                assertEquals(false to 70, awaitItem())
                assertEquals(UpdateResult.NoChanges, app.refresh())
                remote.respondWith(mapOf("size" to "70", "unrelated" to "x"))
                app.refresh()
                testScheduler.runCurrent()
                expectNoEvents()
                for ((text, expected) in listOf("broken" to 40, "0" to 0, null to 40)) {
                    remote.respondWith(text?.let { mapOf("size" to it) }.orEmpty())
                    app.refresh()
                    assertEquals(false to expected, awaitItem())
                }
                assertEquals(2, remote.fetchCount)
                assertEquals(2, remote.activateCount)
                assertEquals(8, remote.refreshCount)
                app.close()
                awaitComplete()
            }
        }

    @Test
    fun sessionUsesRealResolutionAndNoPersistentLayer() =
        runTest {
            val session =
                TestSession.create {
                    set(limit, 6)
                    remote { put("size", "71") }
                }
            val values = session.featured.configValues
            assertEquals(6, values[limit])
            session.reset(limit)
            assertEquals(71, values[limit])
            session.set(limit, 0)
            assertEquals(0, values[limit])
            session.remote.respondWith(emptyMap())
            session.featured.refresh()
            session.reset(limit)
            assertEquals(40, values[limit])
            session.close()
        }
}
