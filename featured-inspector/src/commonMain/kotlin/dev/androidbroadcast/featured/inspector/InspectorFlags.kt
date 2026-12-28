@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.parameters
import dev.androidbroadcast.featured.remoteKey
import dev.androidbroadcast.featured.resolverPolicy
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/** Source names from the Gradle schema, emitted only for an inspector-enabled output. */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
@FeaturedInternalApi
public class InspectorDeclaration(
    internal val path: String,
    internal val getter: String,
    internal val description: String?,
)

internal data class InspectorFlag(
    val group: String,
    val param: ConfigParam<*>,
    val declaration: InspectorDeclaration? = null,
) {
    val type: String =
        when (param.defaultValue) {
            is Boolean -> "Boolean"
            is Int -> "Int"
            is Long -> "Long"
            is Double -> "Double"
            is String -> "String"
            else -> error("Unsupported type for ${param.key}")
        }

    private val searchable =
        listOfNotNull(
            group,
            param.key,
            param.remoteKey,
            type,
            param.resolverPolicy().name,
            declaration?.path,
            declaration?.getter,
            declaration?.description,
        )

    fun matches(term: String): Boolean = searchable.any { it.contains(term, ignoreCase = true) }
}

internal fun inspectorFlags(
    groups: Map<String, ConfigGroup<*>>,
    declarations: Map<String, InspectorDeclaration> = emptyMap(),
): List<InspectorFlag> =
    groups
        .flatMap { (label, group) -> group.parameters().map { InspectorFlag(label, it, declarations[it.key]) } }
        .distinctBy { it.param.key }

internal data class FlagReading(
    val flag: InspectorFlag,
    val reading: ConfigValue<*>,
) {
    val overridden: Boolean get() = reading.source == Source.OVERRIDE
    val forced: Boolean get() = reading.source == Source.FORCED
}

internal data class InspectorFilter(
    val query: String = "",
    val group: String? = null,
    val overridesOnly: Boolean = false,
) {
    private val terms = query.trim().split(whitespace).filter(String::isNotEmpty)

    val active: Boolean get() = terms.isNotEmpty() || group != null || overridesOnly

    fun matches(row: FlagReading): Boolean =
        (group == null || group == row.flag.group) &&
            (!overridesOnly || row.overridden) &&
            terms.all(row.flag::matches)

    private companion object {
        val whitespace = Regex("\\s+")
    }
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
