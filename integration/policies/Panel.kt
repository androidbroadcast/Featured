@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package probe

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.inspector.GeneratedInspectorGroups
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.parameters
import kotlinx.coroutines.runBlocking

private class Store : OverrideStorage {
    private val saved = mutableMapOf<String, String>()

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

public fun panelCheck(): String =
    runBlocking {
        val groups = GeneratedInspectorGroups.groups()
        check(groups.keys == setOf("CheckoutFlags", "BridgeFlags"))
        val fields = groups.values.flatMap { it.parameters() }.associateBy { it.key }
        check(fields.keys == setOf("checkout.express", "checkout.gift", "checkout.limit", "bridge.enabled"))

        @Suppress("UNCHECKED_CAST")
        fun <T : Any> field(key: String) = fields.getValue(key) as ConfigParam<T>
        val express = field<Boolean>("checkout.express")
        val gift = field<Boolean>("checkout.gift")
        val bridge = field<Boolean>("bridge.enabled")
        val limit = field<Int>("checkout.limit")
        val store = FeaturedOverrides(Store())
        Featured.create { overrides(store) }.use { session ->
            Featured.create { overrides(store) }.use { second ->
                val values = session.configValues
                val other = second.configValues
                val before = other.snapshot()
                check(fields.values.all { values.inspect(it).source == Source.DEFAULT })
                values.override(express, true)
                values.override(gift, true)
                values.override(bridge, false)
                values.override(limit, 7)
                check(other[express] && other[gift] && !other[bridge] && other[limit] == 7)
                check(fields.values.all { other.inspect(it).source == Source.OVERRIDE })
                check(!before[express] && !before[gift] && before[bridge] && before[limit] == 12)
                fields.values.forEach { other.resetOverride(it) }
                check(!values[express] && !values[gift] && values[bridge] && values[limit] == 12)
                check(fields.values.all { values.inspect(it).source == Source.DEFAULT })
            }
        }
        "QA passed"
    }

public fun main() {
    println(panelCheck())
}
