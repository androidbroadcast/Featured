@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import app.cash.turbine.test
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.canOverride
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InspectorTest {
    private val limit = generatedParam("checkout.limit", 20, 30, remote = "size")
    private val forced = generatedParam("checkout.forced", false, fixed = true)

    @Test
    fun includesAllGroupFieldsAndMatchesBothKeys() {
        val group = object : ConfigGroup<Unit>({ Unit }, { listOf(limit, forced) }) {}
        val flags = inspectorFlags(mapOf("Checkout" to group, "Repeated" to group))

        assertEquals(listOf(limit, forced), flags.map { it.param })
        assertTrue(flags.first().matches("CHECKOUT"))
        assertTrue(flags.first().matches("size"))
        assertFalse(flags.last().matches("size"))
    }

    @Test
    fun combinesFeatureSelectionAndSearchTermsAcrossMetadata() {
        val flag = generatedParam("checkout.express", false, remote = "fast_checkout", policy = Policy.AllOf)
        val group = object : ConfigGroup<Unit>({ Unit }, { listOf(flag, limit) }) {}
        val declaration = InspectorDeclaration("shop.Payment.newFlow", "useExpress", "Experimental")
        val flags = inspectorFlags(mapOf("Payment" to group), mapOf(flag.key to declaration))
        val row = FlagReading(flags.first(), ConfigValue(true, Source.OVERRIDE))
        val other = FlagReading(flags.last(), ConfigValue(30, Source.DEFAULT))
        val filter = InspectorFilter("   PAYMent   newFlow   fast_  USEexpress\tExperimental boolean allOf ", "Payment", true)
        assertTrue(filter.matches(row))
        assertFalse(filter.matches(other))
        assertFalse(filter.copy(group = "Header").matches(row))
        assertFalse(filter.copy(query = "express missing").matches(row))
        assertFalse(filter.matches(row.copy(reading = ConfigValue(true, Source.REMOTE))))
        assertTrue(InspectorFilter(" INT size ").matches(other))
        assertFalse(InspectorFilter("   ").active)
        assertTrue(InspectorFilter(overridesOnly = true).active)
        assertTrue(InspectorFilter(group = "Payment").active)
    }

    @Test
    fun summaryTruncationNeverChangesTheEditedValue() {
        val text = "  First line\nSecond line\nThird line"
        assertEquals("(empty string)", "".preview())
        assertEquals("  First line Second line…", text.preview())
        assertEquals(text, generatedParam("title", "").parseOverride(text))
    }

    @Test
    fun parsesTypedValuesWithoutChangingStringContents() {
        assertEquals(Int.MIN_VALUE, limit.parseOverride(Int.MIN_VALUE.toString()))
        assertNull(limit.parseOverride("2147483648"))
        assertEquals(Long.MAX_VALUE, generatedParam("long", 0L).parseOverride(Long.MAX_VALUE.toString()))
        assertEquals(false, forced.parseOverride("false"))
        assertNull(forced.parseOverride("False"))
        val ratio = generatedParam("ratio", 0.0)
        assertEquals(1.5, ratio.parseOverride("1.5"))
        assertNull(ratio.parseOverride("NaN"))
        assertNull(ratio.parseOverride("1e400"))
        val label = generatedParam("label", "base")
        assertEquals("", label.parseOverride(""))
        assertEquals("  a\nb ", label.parseOverride("  a\nb "))
    }

    @Test
    fun tracksSourceAndCandidateWhenEffectiveValueStaysEqual() =
        runTest {
            val remote = TestRemoteConfig()
            val storage =
                object : OverrideStorage {
                    private val entries = mutableMapOf<String, String>()

                    override suspend fun load(): Map<String, String> = entries.toMap()

                    override suspend fun set(
                        key: String,
                        value: String,
                    ) {
                        entries[key] = value
                    }

                    override suspend fun remove(key: String) {
                        entries.remove(key)
                    }

                    override suspend fun clear() {
                        entries.clear()
                    }
                }
            val store = FeaturedOverrides(storage)
            Featured.create { overrides(store) }.use { peer ->
                Featured
                    .create {
                        provider(remote)
                        overrides(store)
                    }.use { session ->
                        val values = session.configValues
                        assertTrue(values.canOverride)
                        assertFailsWith<IllegalArgumentException> { values.override(forced, false) }
                        val params = listOf(limit, forced)
                        val initial = listOf(ConfigValue(30, Source.DEFAULT, CandidateStatus.MISSING), ConfigValue(true, Source.FORCED))
                        assertEquals(initial, values.inspectAll(params))
                        values.observeInspections(params).test {
                            assertEquals(initial, awaitItem())
                            remote.respondWith(mapOf("size" to "invalid"))
                            remote.refresh()
                            assertEquals(ConfigValue(30, Source.DEFAULT, CandidateStatus.INVALID), awaitItem().first())
                            remote.respondWith(mapOf("size" to "30"))
                            remote.refresh()
                            assertEquals(ConfigValue(30, Source.REMOTE, CandidateStatus.PRESENT), awaitItem().first())
                            peer.configValues.override(limit, 30)
                            assertEquals(ConfigValue(30, Source.OVERRIDE), awaitItem().first())
                            values.resetOverride(limit)
                            assertEquals(ConfigValue(30, Source.REMOTE, CandidateStatus.PRESENT), awaitItem().first())
                            session.close()
                            awaitComplete()
                        }
                    }
            }
            Featured.create().use { assertFalse(it.configValues.canOverride) }
        }
}
