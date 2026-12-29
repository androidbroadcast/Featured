@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.DiagnosticFrame
import dev.androidbroadcast.featured.Layer
import dev.androidbroadcast.featured.Resolution
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.parameters
import dev.androidbroadcast.featured.remoteKey
import dev.androidbroadcast.featured.requireMutable
import dev.androidbroadcast.featured.resolverPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Selection in an override control. Auto removes the stored entry. */
public enum class OverrideChoice { Auto, On, Off }

public enum class OverrideAccess { Disabled, NoStore, File, Custom }

/** Display data for a QA control. Application decisions still use generated getters. */
public class OverrideRow internal constructor(
    public val group: String,
    param: ConfigParam<*>,
    buildDefault: Any,
    result: Resolution,
    writable: Boolean,
) {
    public val key: String = param.key
    public val type: String = param.typeName()
    public val remoteKey: String? = param.remoteKey
    public val policy: String = param.resolverPolicy().name
    public val text: String = result.reading.value.toString()
    public val source: Source = result.reading.source
    public val candidate: CandidateStatus = result.automatic.candidate
    public val automaticText: String = result.automatic.value.toString()
    public val automaticSource: Source = result.automatic.source
    public val defaultText: String = buildDefault.toString()
    public val differsFromDefault: Boolean = result.reading.value != buildDefault
    public val editable: Boolean = writable && source != Source.FORCED
    public val choice: OverrideChoice? =
        when {
            type != "Boolean" -> null
            source != Source.OVERRIDE -> OverrideChoice.Auto
            result.reading.value == true -> OverrideChoice.On
            else -> OverrideChoice.Off
        }
}

internal fun ConfigParam<*>.typeName(): String =
    when (defaultValue) {
        is Boolean -> "Boolean"
        is Int -> "Int"
        is Long -> "Long"
        is Double -> "Double"
        is String -> "String"
        else -> error("Unsupported type for $key")
    }

private fun ConfigParam<*>.validated(input: String): String {
    val parsed: Any? =
        when (defaultValue) {
            is Boolean -> input.toBooleanStrictOrNull()
            is Int -> input.toIntOrNull()
            is Long -> input.toLongOrNull()
            is Double -> input.toDoubleOrNull()?.takeIf { it.isFinite() }
            is String -> input
            else -> null
        }
    return requireNotNull(parsed) { "Invalid ${typeName()} for $key" }.toString()
}

/** Review this set before confirming. A null value means remove the override. */
public class OverridePlan internal constructor(
    internal val editor: OverrideEditor,
    internal val layer: Layer,
    internal val changes: Map<String, String?>,
) {
    public val entries: Map<String, String?> get() = changes.toMap()
}

internal class Undo(
    val restore: Map<String, String?>,
    val revision: Any,
)

public class OverrideConflict internal constructor() :
    IllegalStateException("Overrides changed in another edit. Review the current values and try again.")

/** A custom store may have completed some per-key writes. The shared layer already reflects them. */
public class OverrideWriteFailure internal constructor(
    public val appliedKeys: Set<String>,
    cause: Throwable,
) : IllegalStateException("Could not finish saving overrides. Check storage and retry.", cause)

/**
 * Session-scoped model for custom QA screens. Pass the same coordinator to all accounts.
 * No disk access or commands occur when reading [rows], [observeRows] or making a plan.
 */
public class OverrideEditor(
    private val values: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    allowOverrides: Boolean = true,
) {
    private val coordinator = values.binding as? Coordinator
    public val access: OverrideAccess =
        when {
            !allowOverrides -> OverrideAccess.Disabled
            coordinator == null -> OverrideAccess.NoStore
            coordinator.fileBacked -> OverrideAccess.File
            else -> OverrideAccess.Custom
        }
    public val writable: Boolean get() = access == OverrideAccess.File || access == OverrideAccess.Custom

    private val fields = groups.flatMap { (label, group) -> group.parameters().map { label to it } }.distinctBy { it.second.key }
    private val params = fields.map { it.second }
    private val byKey = params.associateBy { it.key }
    private val lock = Mutex()
    private var undo: Undo? = null
    private val available = MutableStateFlow(false)
    public val canUndo: StateFlow<Boolean> = available.asStateFlow()

    private fun present(frame: DiagnosticFrame): List<OverrideRow> =
        fields.mapIndexed { index, (group, param) ->
            OverrideRow(group, param, values.defaultValue(param), frame.rows[index], writable)
        }

    public fun rows(): List<OverrideRow> = present(values.diagnosticFrame(params))

    public fun observeRows(): Flow<List<OverrideRow>> = values.observeDiagnostics(params).map(::present)

    /** Validate every proposed value before taking the shared installation lock. */
    public fun preview(changes: Map<String, String?>): OverridePlan {
        check(writable) { "Overrides are read only" }
        values.requireOpen()
        val layer = checkNotNull(coordinator).state.value
        val validated =
            changes.keys.sorted().associateWith { key ->
                val param = requireNotNull(byKey[key]) { "Unknown flag $key" }
                param.requireMutable()
                changes[key]?.let { param.validated(it) }
            }
        return OverridePlan(this, layer, validated)
    }

    /** Include hidden rows, and preserve locked and unrelated entries. A null group selects all groups. */
    public fun previewReset(group: String? = null): OverridePlan {
        check(writable) { "Overrides are read only" }
        values.requireOpen()
        val frame = values.diagnosticFrame(params)
        val changes = present(frame).filter { (group == null || it.group == group) && it.source == Source.OVERRIDE }
        return OverridePlan(this, checkNotNull(frame.layer), changes.map { it.key }.sorted().associateWith { null })
    }

    public suspend fun select(
        key: String,
        choice: OverrideChoice,
    ) {
        require(byKey[key]?.defaultValue is Boolean) { "Expected a Boolean flag for $key" }
        set(
            key,
            when (choice) {
                OverrideChoice.Auto -> null
                OverrideChoice.On -> "true"
                OverrideChoice.Off -> "false"
            },
        )
    }

    public suspend fun set(
        key: String,
        input: String?,
    ): Unit = apply(preview(mapOf(key to input)))

    public suspend fun apply(plan: OverridePlan) {
        require(plan.editor === this) { "A preview belongs to a different editor" }
        if (plan.changes.isEmpty()) return
        lock.withLock {
            try {
                undo = checkNotNull(coordinator).edit(values, plan.changes, expected = plan.layer)
                available.value = true
            } catch (failure: OverrideWriteFailure) {
                if (failure.appliedKeys.isNotEmpty()) forget()
                throw failure
            }
        }
    }

    /** Reject conflicting writes, even when a peer has restored the same value in the meantime. */
    public suspend fun undo() {
        lock.withLock {
            val last = checkNotNull(undo) { "No pending edit" }
            try {
                checkNotNull(coordinator).edit(values, last.restore, revision = last.revision)
            } catch (failure: OverrideWriteFailure) {
                if (failure.appliedKeys.isNotEmpty()) forget()
                throw failure
            } catch (failure: OverrideConflict) {
                forget()
                throw failure
            }
            forget()
        }
    }

    private fun forget() {
        undo = null
        available.value = false
    }
}
