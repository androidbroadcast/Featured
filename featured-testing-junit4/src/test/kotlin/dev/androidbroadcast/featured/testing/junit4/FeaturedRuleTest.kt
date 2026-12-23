@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.testing.junit4

import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

internal class FeaturedRuleTest {
    private val limit = generatedParam("limit", 20, 40, "size")
    private val fixed = generatedParam("restricted", true, fixed = false)
    private var graph: Featured? = null
    private val environment =
        TestEnvironment { installed ->
            val old = graph
            graph = installed
            AutoCloseable { graph = old }
        }

    private fun FeaturedRule.evaluate(block: () -> Unit) {
        apply(
            object : Statement() {
                override fun evaluate() = block()
            },
            Description.EMPTY,
        ).evaluate()
    }

    @Test
    fun featureFlagReferenceWorksAcrossTheRuleLifecycle() {
        val param = generatedParam("express", false)
        val flag = FeatureFlag(param)
        val rule = FeaturedRule(environment) { set(flag, true) }
        rule.evaluate {
            runBlocking {
                val values = checkNotNull(graph).configValues
                assertEquals(true, values[param])
                rule.set(flag, false)
                assertEquals(false, values[param])
                rule.reset(flag)
                assertEquals(false, values[param])
                assertFailsWith<IllegalArgumentException> { rule.set(FeatureFlag(fixed), true) }
            }
        }
    }

    @Test
    fun j01J02J05() {
        val rule =
            FeaturedRule(environment) {
                set(limit, 6)
                remote { put("size", "20") }
            }
        assertFailsWith<IllegalStateException> { rule.remote }
        rule.evaluate {
            val app = checkNotNull(graph)
            val values = app.configValues
            assertEquals(6, values[limit])
            runBlocking {
                rule.set(limit, 10)
                assertEquals(10, values[limit])
                rule.reset(limit)
                assertEquals(20, values[limit])
                rule.remote.respondWith(mapOf("size" to "42"))
                assertEquals(20, values[limit])
                app.refresh()
                assertEquals(42, values[limit])
                assertEquals(1, rule.remote.refreshCount)
            }
        }
        assertNull(graph)
        assertFailsWith<IllegalStateException> { rule.remote }
    }

    @Test
    fun j03J04CleanupAndIsolation() {
        var old: Featured? = null
        assertFailsWith<IllegalStateException> {
            FeaturedRule(environment) { set(limit, 1) }.evaluate {
                old = graph
                error("failed test")
            }
        }
        assertNull(graph)
        runBlocking { assertNull(checkNotNull(old).configValues.observe(limit).firstOrNull()) }
        assertFailsWith<IllegalArgumentException> { FeaturedRule(environment) { set(fixed, false) }.evaluate { error("launched") } }
        assertNull(graph)
        FeaturedRule(environment).evaluate {
            assertEquals(40, graph!!.configValues[limit])
            assertFailsWith<IllegalStateException> { FeaturedRule(environment).evaluate {} }
            FeaturedRule(TestEnvironment { AutoCloseable {} }).evaluate {}
        }
        val original = AssertionError("test")
        val cleanup = IllegalStateException("cleanup")
        val thrown =
            assertFailsWith<AssertionError> {
                FeaturedRule(TestEnvironment { AutoCloseable { throw cleanup } }).evaluate { throw original }
            }
        assertSame(original, thrown)
        assertSame(cleanup, thrown.suppressed.single())
        assertFailsWith<IllegalArgumentException> {
            FeaturedRule(TestEnvironment { throw IllegalArgumentException() }).evaluate { error("launched") }
        }
    }

    @Test
    fun j06NoDiskContamination() {
        val dir = Files.createTempDirectory("featured-rule").toFile()
        try {
            val store = FileOverrideStorage(dir.resolve("flags").path)
            val real =
                runBlocking {
                    Featured.create { overrides(FeaturedOverrides(store)) }.also { it.configValues.override(limit, 7) }
                }
            graph = real
            FeaturedRule(environment) { set(limit, 9) }.evaluate { assertEquals(9, graph!!.configValues[limit]) }
            assertSame(real, graph)
            assertEquals("7", runBlocking { store.load()["limit"] })
            real.close()
        } finally {
            dir.deleteRecursively()
        }
    }
}
