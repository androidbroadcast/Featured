@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.parameters
import dev.androidbroadcast.featured.remoteKey

internal data class InspectorFlag(
    val group: String,
    val param: ConfigParam<*>,
) {
    fun matches(query: String): Boolean =
        group.contains(query, ignoreCase = true) ||
            param.key.contains(query, ignoreCase = true) ||
            param.remoteKey?.contains(query, ignoreCase = true) == true
}

internal fun inspectorFlags(groups: Map<String, ConfigGroup<*>>): List<InspectorFlag> =
    groups
        .flatMap { (label, group) -> group.parameters().map { InspectorFlag(label, it) } }
        .distinctBy { it.param.key }

internal data class FlagReading(
    val flag: InspectorFlag,
    val reading: ConfigValue<*>,
) {
    val overridden: Boolean get() = reading.source == Source.OVERRIDE
}

internal fun <T : Any> ConfigParam<T>.parseOverride(input: String): T? {
    @Suppress("UNCHECKED_CAST")
    return when (defaultValue) {
        is Boolean -> input.toBooleanStrictOrNull()
        is Int -> input.toIntOrNull()
        is Long -> input.toLongOrNull()
        is Double -> input.toDoubleOrNull()?.takeIf { it.isFinite() }
        is String -> input
        else -> null
    } as T?
}
