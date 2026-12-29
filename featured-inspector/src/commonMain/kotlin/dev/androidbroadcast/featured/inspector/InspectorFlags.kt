@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.Resolution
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
    internal val output: String?,
    internal val profile: String?,
    internal val origin: String?,
) {
    public constructor(path: String, getter: String, description: String?) : this(path, getter, description, null, null, null)
}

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
    val automatic: ConfigValue<*> = reading,
    val candidateValue: Any? = null,
    val buildDefault: Any = flag.param.defaultValue,
    val favorite: Boolean = false,
) {
    val key: String get() = flag.param.key
    val status: CandidateStatus get() = automatic.candidate
    val changed: Boolean get() = reading.value != buildDefault
    val overridden: Boolean get() = reading.source == Source.OVERRIDE
    val forced: Boolean get() = reading.source == Source.FORCED
}

internal fun InspectorFlag.reading(
    result: Resolution,
    default: Any,
    favorite: Boolean,
): FlagReading = FlagReading(this, result.reading, result.automatic, result.candidate, default, favorite)

internal val problemStatuses = listOf(CandidateStatus.INVALID, CandidateStatus.ERROR, CandidateStatus.MISSING, CandidateStatus.DISCONNECTED)

internal data class InspectorFilter(
    val query: String = "",
    val group: String? = null,
    val overridesOnly: Boolean = false,
    val different: Boolean = false,
    val problem: CandidateStatus? = null,
    val favoritesOnly: Boolean = false,
    val remoteKey: String? = null,
) {
    private val terms = query.trim().split(whitespace).filter(String::isNotEmpty)

    val additional: String get() =
        listOfNotNull(
            if (different) "Different from default" else null,
            if (favoritesOnly) "Favorites" else null,
            problem?.name,
            remoteKey?.let { "Remote = $it" },
        ).joinToString(" · ")

    val active: Boolean get() =
        terms.isNotEmpty() || group != null || overridesOnly || different || problem != null || favoritesOnly ||
            remoteKey != null

    fun matches(row: FlagReading): Boolean =
        (group == null || group == row.flag.group) &&
            (!overridesOnly || row.overridden) &&
            (!different || row.changed) &&
            (!favoritesOnly || row.favorite) &&
            (problem == null || (problem in problemStatuses && row.status == problem)) &&
            (remoteKey == null || remoteKey == row.flag.param.remoteKey) &&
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
