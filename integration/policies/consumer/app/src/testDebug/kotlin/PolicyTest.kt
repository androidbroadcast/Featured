@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package probe.app

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.parameters
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import probe.canUseExpressCheckout
import probe.rollout.canUseRollout
import probe.rollout.rolloutWithResolver
import probe.selection

private class Store : OverrideStorage {
    private val saved = mutableMapOf("checkout.express" to "false", "app.entry" to "false")

    override suspend fun load(): Map<String, String> = saved.toMap()

    override suspend fun set(
        key: String,
        value: String,
    ) {
        saved[key] = value
    }

    override suspend fun remove(key: String) {
        saved.remove(key)
    }

    override suspend fun clear(): Unit = saved.clear()
}

class PolicyTest {
    @Test
    fun applicationAndInternalAarFlagsShareOneDecisionAcrossSessions() =
        runBlocking {
            val groups = inspectorGroups()
            assertEquals(setOf("LocalFlags", "BridgeFlags", "CheckoutFlags", "RolloutFlags"), groups.keys)
            val fields = groups.values.flatMap { it.parameters() }
            check(fields.any { it.key == "checkout.gift" })

            @Suppress("UNCHECKED_CAST")
            val express = fields.single { it.key == "checkout.express" } as ConfigParam<Boolean>
            val entry = fields.single { it.key == "app.entry" }
            val store = FeaturedOverrides(Store())
            val locked = BuildConfig.FLAVOR == "beta"
            val expected = if (locked) Source.FORCED else Source.OVERRIDE
            Featured.create { overrides(store) }.use { session ->
                Featured.create { overrides(store) }.use { other ->
                    val first = session.configValues
                    val second = other.configValues
                    val before = second.snapshot()

                    @Suppress("UNCHECKED_CAST")
                    val confirmation = fields.single { it.key == "rollout.confirmation" } as ConfigParam<Boolean>

                    @Suppress("UNCHECKED_CAST")
                    val combined = fields.single { it.key == "rollout.combined" } as ConfigParam<Boolean>
                    first.override(confirmation, true)
                    assertEquals(locked, second.canUseRollout())
                    first.override(combined, true)
                    check(second.rolloutWithResolver())
                    first.resetOverride(confirmation)
                    first.resetOverride(combined)
                    check(!second.canUseRollout() && !second.rolloutWithResolver())
                    assertEquals(locked, first.isEntryEnabled())
                    assertEquals(locked, first.snapshot(LocalFlags).isEntryEnabled())
                    assertEquals(locked, before[express])
                    assertEquals(locked, before.canUseExpressCheckout())
                    assertEquals(expected, first.inspect(entry).source)
                    assertEquals(expected, second.inspect(express).source)
                    if (locked) {
                        check(runCatching { first.override(LocalFlags.entry, false) }.exceptionOrNull() is IllegalArgumentException)
                        check(runCatching { first.resetOverride(express) }.exceptionOrNull() is IllegalArgumentException)
                    } else {
                        first.override(LocalFlags.entry, true)
                        first.override(express, true)
                        check(second.isEntryEnabled() && second[express])
                        check(second.canUseExpressCheckout())
                        check(!before.isEntryEnabled() && !before[express])
                        first.resetOverride(express)
                        first.resetOverride(LocalFlags.entry)
                        check(!second.isEntryEnabled() && !second[express])
                    }
                    check(selection(false).startsWith(if (locked) "FT_EXPRESS_" else "FT_STANDARD_"))
                }
            }
        }
}
