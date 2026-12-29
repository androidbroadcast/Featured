@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured.inspector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ChangesPanel(
    state: InspectorState,
    stable: Boolean,
) {
    Text("Compare active configurations", style = MaterialTheme.typography.titleMedium)
    if (!stable) {
        Text("This provider does not supply stable snapshots. Live values are still available.")
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton({ state.first = state.history.snapshot() }) { Text("Capture A") }
            TextButton({ state.second = state.history.snapshot() }) { Text("Capture B") }
        }
    }
    val first = state.first
    val second = state.second
    first?.let { Text("A · ${it.time}") }
    second?.let { Text("B · ${it.time}") }
    if (first != null && second != null) {
        val changes = remember(first, second) { first.diff(second) }
        if (changes.isEmpty()) Text("No differences.")
        for (change in changes) {
            Text(change.key, style = MaterialTheme.typography.titleSmall)
            DifferenceText(change)
        }
    }
    HorizontalDivider()
    Text("Session history", style = MaterialTheme.typography.titleMedium)
    if (!state.history.enabled) {
        Text("Recording is disabled by the host.")
        return
    }
    val events by state.history.entries.collectAsState()
    var key by remember { mutableStateOf("") }
    var cause by remember { mutableStateOf<Cause?>(null) }
    var limit by remember { mutableIntStateOf(30) }
    Text("Up to ${state.host.historyLimit} changes while open. Rapid updates may be coalesced.")
    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Filter by application key") }, singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (item in Cause.entries) {
            FilterChip(cause == item, { cause = if (cause == item) null else item }, { Text(item.name) })
        }
    }
    TextButton(state.history::clear) { Text("Clear history") }
    val visible =
        events.asReversed().filter {
            it.change.key.contains(key, ignoreCase = true) && (cause == null || it.cause == cause)
        }
    if (visible.isEmpty()) Text("No matching events.")
    for (event in visible.take(limit)) {
        HorizontalDivider()
        Text("${event.change.key} · ${event.cause}", style = MaterialTheme.typography.titleSmall)
        Text(event.time.toString(), style = MaterialTheme.typography.bodySmall)
        DifferenceText(event.change)
    }
    if (limit < visible.size) TextButton({ limit += 30 }) { Text("Show earlier changes") }
}

@Composable
private fun DifferenceText(diff: Difference) {
    val old = diff.before
    val new = diff.after
    Text("Value · ${old.value.displayValue()} → ${new.value.displayValue()}")
    Text("Source · ${old.source} → ${new.source}")
    Text("Candidate · ${old.status} → ${new.status}")
    if (diff.automaticChanged && (old.automatic != old.value || new.automatic != new.value)) {
        Text("Auto · ${old.automatic.displayValue()} (${old.automaticSource}) → ${new.automatic.displayValue()} (${new.automaticSource})")
    }
    if (diff.candidateChanged) {
        Text("Typed input · ${old.candidate?.displayValue() ?: "—"} → ${new.candidate?.displayValue() ?: "—"}")
    }
}

@Composable
internal fun PresetPanel(
    state: InspectorState,
    rows: List<FlagReading>,
) {
    val library = state.host.preferences.presets
    val entries by library.entries.collectAsState()
    var name by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    val current = remember(rows) { Preset.capture(rows) }

    fun attempt(action: () -> Unit) {
        message = null
        try {
            action()
        } catch (error: IllegalArgumentException) {
            message = error.message
        } catch (_: IllegalStateException) {
            message = "Cannot edit this session."
        }
    }

    fun review(preset: Preset) {
        state.review = Review(preset.preview(rows, state.editor), preset = true)
    }

    fun export(preset: Preset) {
        val policy = state.host.reports
        val safe = preset.reviewed(policy)
        require(ReportField.Key in policy.fields && ReportField.Type in policy.fields && safe.entries.isNotEmpty()) {
            "The host has not allowed these values for sharing."
        }
        state.preview = safe.json()
    }

    Text("Local override presets", style = MaterialTheme.typography.titleMedium)
    Text("Saved in memory with the host's preferences. Only explicitly allowed keys and values can be exported.")
    if (!state.editor.writable) {
        Text("This session is read only. Applying a preset is disabled.")
    }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("New preset name") }, singleLine = true)
    FlowRow {
        TextButton({
            attempt {
                library.save(name, current)
                name = ""
            }
        }, enabled = current.entries.isNotEmpty()) {
            Text("Save current · ${current.entries.size}")
        }
        TextButton({ attempt { export(current) } }, enabled = current.entries.isNotEmpty()) { Text("Review export") }
    }
    for ((label, preset) in entries) {
        HorizontalDivider()
        Text("$label · ${preset.entries.size}", style = MaterialTheme.typography.titleSmall)
        Text(preset.entries.joinToString { it.key })
        FlowRow {
            TextButton({ attempt { review(preset) } }, enabled = state.editor.writable && !state.pending) { Text("Review changes") }
            TextButton({ attempt { export(preset) } }) { Text("Export") }
            TextButton({
                attempt {
                    library.rename(label, name)
                    name = ""
                }
            }) { Text("Rename") }
            if (remove == label) {
                TextButton({
                    library.delete(label)
                    remove = null
                }) { Text("Confirm delete") }
                TextButton({ remove = null }) { Text("Keep") }
            } else {
                TextButton({ remove = label }) { Text("Delete") }
            }
        }
    }
    HorizontalDivider()
    Text("Import JSON", style = MaterialTheme.typography.titleMedium)
    Text("Review every key and value. Applying a preset leaves unrelated overrides unchanged.")
    OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("Preset JSON") }, maxLines = 4)
    FlowRow {
        TextButton(
            { attempt { review(Preset.decode(input)) } },
            enabled = state.editor.writable && !state.pending,
        ) { Text("Review import") }
        state.host.incomingPreset?.let { payload ->
            TextButton({ attempt { review(Preset.decode(payload)) } }, enabled = state.editor.writable && !state.pending) {
                Text("Review from host")
            }
        }
    }
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
