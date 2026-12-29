@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)
@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured.inspector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.DiagnosticFrame

internal enum class Panel { Filters, Provider, Changes, Presets }

@Composable
internal fun InspectorTools(
    state: InspectorState,
    rows: List<FlagReading>,
    frame: DiagnosticFrame,
    panel: Panel,
) {
    val close = { state.panel = null }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 620.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Inspector tools", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(close) { Text("Done") }
                }
                key(panel) {
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (item in Panel.entries) {
                                FilterChip(item == panel, { state.panel = item }, { Text(item.name) })
                            }
                        }
                        HorizontalDivider()
                        when (panel) {
                            Panel.Filters -> FilterPanel(state, rows)
                            Panel.Provider -> ProviderPanel(state, frame)
                            Panel.Changes -> ChangesPanel(state, frame.stable)
                            Panel.Presets -> PresetPanel(state, rows)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPanel(
    state: InspectorState,
    rows: List<FlagReading>,
) {
    val filter = state.filter
    val undo by state.editor.canUndo.collectAsState()
    val shown = rows.count(filter::matches)
    Text("$shown of ${rows.size} flags", style = MaterialTheme.typography.titleMedium)
    Text("Counts include all connected groups. Filters apply together.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(filter.favoritesOnly, { state.filterBy(filter.copy(favoritesOnly = !filter.favoritesOnly)) }, {
            Text("Favorites · ${rows.count { it.favorite }}")
        })
        FilterChip(filter.different, { state.filterBy(filter.copy(different = !filter.different)) }, {
            Text("Different from build default · ${rows.count { it.changed }}")
        })
    }
    Text("Remote candidate in Auto", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (status in problemStatuses) {
            FilterChip(filter.problem == status, {
                state.filterBy(filter.copy(problem = status.takeUnless { filter.problem == it }))
            }, { Text("${status.name} · ${rows.count { it.status == status }}") })
        }
    }
    filter.remoteKey?.let { Text("Exact remote key · $it") }
    if (filter.active) TextButton({ state.filterBy(InspectorFilter()) }) { Text("Clear all filters") }
    if (state.editor.writable) {
        HorizontalDivider()
        Text("Shared overrides", style = MaterialTheme.typography.titleMedium)
        Text(state.storageScope)
        if (undo) TextButton(state::undo, enabled = !state.pending) { Text("Undo last edit") }
        val groups = rows.filter { it.overridden }.groupingBy { it.flag.group }.eachCount()
        for ((group, count) in groups) {
            TextButton({ state.reviewReset(group) }, enabled = !state.pending) { Text("Reset $group · $count") }
        }
    }
}

@Composable
private fun ProviderPanel(
    state: InspectorState,
    frame: DiagnosticFrame,
) {
    val provider = state.provider
    val status by provider.status.collectAsState()
    if (!frame.connected) {
        Text("No provider connected.")
        return
    }
    Text(state.host.providerName ?: "Provider name unknown", style = MaterialTheme.typography.titleMedium)
    Text(
        when (provider.openingFailed) {
            true -> "Initialization failed"
            false -> "Initialization succeeded"
            null -> "Initialization unknown"
        },
    )
    Text(
        when {
            frame.initializationFailed -> "Active version still has an initialization error"
            provider.openingFailed == true -> "Active version recovered"
            else -> "Active version connected"
        },
    )
    val pending = state.host.pending
    if (pending == null) {
        Text("Pending notifications unknown")
    } else {
        val update by pending.collectAsState()
        Text(
            update?.let { notification ->
                notification.keys?.let { "Pending notification · ${it.size} remote keys" } ?: "Pending notification · full invalidation"
            } ?: "No pending notification",
        )
    }
    Text(
        when (status.staged) {
            true -> "Fetch succeeded. Activation unconfirmed."
            false -> "Activation completed."
            null -> "Staged data unknown"
        },
    )
    Text("A notification or fetch alone does not change active values.")
    HorizontalDivider()
    Text("Last command in this panel", style = MaterialTheme.typography.titleMedium)
    val last = status.last
    if (last == null) {
        Text("None observed")
    } else {
        Text("${last.command} · ${last.outcome} · ${last.millis} ms", Modifier.testTag("featured-last-operation"))
        Text(last.time.toString(), style = MaterialTheme.typography.bodySmall)
    }
    if (status.running != null) {
        Text("${status.running} in progress")
        TextButton(state::cancelCommand) { Text("Cancel command") }
    } else {
        val allowed = provider.available - status.unsupported
        if (allowed.isEmpty()) Text("No commands available.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (action in allowed.sorted()) {
                TextButton({ state.execute(action) }, modifier = Modifier.testTag("featured-command-$action"), enabled = !state.pending) {
                    Text(action.name)
                }
            }
        }
    }
}

@Composable
internal fun ReviewDialog(
    change: Review,
    rows: List<FlagReading>,
    state: InspectorState,
) {
    val entries = change.plan.entries
    val count = entries.size
    val hidden = rows.count { it.key in entries && !state.filter.matches(it) }
    val dismiss = { state.review = null }
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                when {
                    change.preset -> "Apply $count overrides?"
                    change.group != null -> "Reset ${change.group} · $count overrides?"
                    count == 1 -> "Reset 1 override?"
                    else -> "Reset $count overrides?"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.storageScope)
                Text("$hidden hidden by filters. Unrelated overrides are preserved.")
                if (!change.preset) {
                    Text("Each account will use its own active values or build defaults.")
                }
                for (row in rows.filter { it.key in entries }) {
                    val next = entries[row.key]?.displayValue() ?: "Auto"
                    Text("${row.key} · ${row.flag.type}\n${row.reading.value.displayValue()} (${row.reading.source}) → $next")
                }
            }
        },
        confirmButton = {
            TextButton({ state.confirm(change) }, enabled = count > 0 && !state.pending && state.editor.writable) {
                Text(if (change.preset) "Apply" else "Reset")
            }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Suppress("DEPRECATION")
@Composable
internal fun CopyPreview(
    text: String,
    onClose: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var failed by remember(text) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Review before copying") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(text, Modifier.testTag("featured-copy-preview"))
                if (failed) Text("Clipboard unavailable. Try again.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({
                try {
                    clipboard.setText(AnnotatedString(text))
                    onClose()
                } catch (_: Exception) {
                    failed = true
                }
            }) { Text("Copy") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
