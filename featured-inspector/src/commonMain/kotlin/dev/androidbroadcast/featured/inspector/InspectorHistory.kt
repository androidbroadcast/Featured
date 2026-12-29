@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.DiagnosticFrame
import dev.androidbroadcast.featured.Resolution
import dev.androidbroadcast.featured.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.Instant

internal enum class Cause { Unknown, Edit, Reset, Undo, Preset, Refresh, Activate }

internal data class ReadingState(
    val value: Any,
    val source: Source,
    val status: CandidateStatus,
    val automatic: Any,
    val automaticSource: Source,
    val candidate: Any?,
) {
    constructor(result: Resolution) : this(
        result.reading.value,
        result.reading.source,
        result.automatic.candidate,
        result.automatic.value,
        result.automatic.source,
        result.candidate,
    )
}

internal data class Difference(
    val key: String,
    val before: ReadingState,
    val after: ReadingState,
) {
    val valueChanged: Boolean get() = before.value != after.value
    val sourceChanged: Boolean get() = before.source != after.source
    val statusChanged: Boolean get() = before.status != after.status
    val candidateChanged: Boolean get() = before.candidate != after.candidate
    val automaticChanged: Boolean get() = before.automatic != after.automatic || before.automaticSource != after.automaticSource
}

internal data class Capture(
    val time: Instant,
    val rows: Map<String, ReadingState>,
) {
    fun diff(other: Capture): List<Difference> =
        rows.mapNotNull { (key, old) ->
            val current = other.rows.getValue(key)
            if (old == current) null else Difference(key, old, current)
        }
}

internal data class HistoryEntry(
    val time: Instant,
    val change: Difference,
    val cause: Cause,
    val id: Long,
)

internal class InspectorHistory(
    private val values: ConfigValues,
    flags: List<InspectorFlag>,
    private val limit: Int,
) {
    private val params = flags.map { it.param }
    private var previous: Capture? = null
    private var sequence = 0L
    private val records = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries = records.asStateFlow()
    val enabled: Boolean get() = limit > 0

    private fun capture(frame: DiagnosticFrame) =
        Capture(
            Clock.System.now(),
            buildMap { params.forEachIndexed { index, param -> put(param.key, ReadingState(frame.rows[index])) } },
        )

    fun snapshot(): Capture? {
        try {
            values.requireOpen()
        } catch (_: IllegalStateException) {
            return null
        }
        val frame = values.diagnosticFrame(params)
        return if (frame.stable) capture(frame) else null
    }

    fun clear() {
        records.value = emptyList()
    }

    fun observe(frame: DiagnosticFrame) {
        if (!enabled) return
        val current = capture(frame)
        val changes = previous?.diff(current).orEmpty()
        previous = current
        if (changes.isNotEmpty()) {
            val new = changes.takeLast(limit).map { HistoryEntry(current.time, it, Cause.Unknown, ++sequence) }
            records.value = (records.value + new).takeLast(limit)
        }
    }

    // Only label a confirmed, single transition for the affected keys. External updates,
    // interrupted requests and multiple overlapping transitions keep an unknown cause.
    suspend fun track(
        cause: Cause,
        keys: Set<String>? = null,
        action: suspend () -> Boolean,
    ) {
        if (!enabled) {
            action()
            return
        }
        observe(values.diagnosticFrame(params))
        val mark = sequence
        if (!action()) return
        observe(values.diagnosticFrame(params))
        val changed = records.value.filter { it.id > mark }.groupBy { it.change.key }
        records.value =
            records.value.map {
                val key = it.change.key
                val change = it.change
                val matches =
                    when (cause) {
                        Cause.Refresh, Cause.Activate -> change.automaticChanged || change.candidateChanged || change.statusChanged
                        else -> change.before.source == Source.OVERRIDE || change.after.source == Source.OVERRIDE
                    }
                if (matches && (keys == null || key in keys) && changed[key]?.singleOrNull() == it && it.cause == Cause.Unknown) {
                    it.copy(cause = cause)
                } else {
                    it
                }
            }
    }
}
