@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)
@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured.inspector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.overrides.canOverride
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.remoteKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmSynthetic
import kotlin.native.HiddenFromObjC

/**
 * Inspects the generated [groups] for the supplied session. Map keys are section labels.
 * A session configured with FeaturedOverrides can change and reset non-forced values.
 * Embed this screen under a Material theme in a debug or internal build.
 */
@Composable
public fun FeatureFlagsDebugScreen(
    configValues: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    modifier: Modifier = Modifier,
) {
    FeatureFlagsDebugScreen(configValues, groups, modifier, allowOverrides = true)
}

/** Entry point for the application's generated screen. A profile can only restrict access. */
@OptIn(ExperimentalObjCRefinement::class)
@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
@Composable
public fun FeatureFlagsDebugScreen(
    configValues: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    modifier: Modifier,
    allowOverrides: Boolean,
) {
    val flags = remember(groups) { inspectorFlags(groups) }
    var query by rememberSaveable { mutableStateOf("") }
    var overriddenOnly by rememberSaveable { mutableStateOf(false) }
    key(configValues, flags, allowOverrides) {
        Inspector(configValues, flags, query, { query = it }, overriddenOnly, { overriddenOnly = it }, modifier, allowOverrides)
    }
}

@Composable
private fun Inspector(
    values: ConfigValues,
    flags: List<InspectorFlag>,
    query: String,
    onQueryChange: (String) -> Unit,
    overriddenOnly: Boolean,
    onFilterChange: (Boolean) -> Unit,
    modifier: Modifier,
    allowOverrides: Boolean,
) {
    val scope = rememberCoroutineScope()
    val params = remember(flags) { flags.map { it.param } }
    val initial = remember(values, params) { values.inspectAll(params) }
    val readings by remember(values, params) { values.observeInspections(params) }.collectAsState(initial)
    val rows = flags.zip(readings, ::FlagReading)
    val overrides = rows.filter { it.overridden }
    val visible = rows.filter { it.flag.matches(query.trim()) && (!overriddenOnly || it.overridden) }
    val writable = allowOverrides && values.canOverride
    var pending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    fun write(
        failureMessage: String,
        operation: suspend () -> Unit,
    ) {
        if (!writable || pending) return
        pending = true
        failure = null
        scope.launch {
            try {
                operation()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failure = error.message?.let { "$failureMessage $it" } ?: failureMessage
            } finally {
                pending = false
            }
        }
    }

    if (writable && confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            modifier = Modifier.padding(horizontal = 24.dp),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            title = { Text(if (overrides.size == 1) "Reset 1 override?" else "Reset ${overrides.size} overrides?") },
            text = { Text("This clears all local overrides in the connected groups, including flags hidden by search.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        write("Couldn't finish resetting overrides.") {
                            overrides.forEach { values.resetOverride(it.flag.param) }
                        }
                    },
                    enabled = overrides.isNotEmpty(),
                ) { Text("Reset") }
            },
            dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } },
        )
    }

    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Feature flags", style = MaterialTheme.typography.headlineSmall)
        if (!allowOverrides) {
            Text("Read only. This profile disables overrides.", style = MaterialTheme.typography.bodyMedium)
        } else if (!writable) {
            Text("Read only. This session has no FeaturedOverrides store.", style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Search flags") },
            singleLine = true,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(overriddenOnly, { onFilterChange(!overriddenOnly) }, { Text("Overrides only") })
            if (writable && overrides.isNotEmpty()) {
                TextButton({ confirmReset = true }, enabled = !pending) { Text("Reset all") }
            }
        }
        failure?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (visible.isEmpty()) {
                item {
                    Text(if (flags.isEmpty()) "No flag groups connected." else "No flags match the current filters.")
                }
            }
            visible.groupBy { it.flag.group }.forEach { (group, entries) ->
                item(key = "group:$group") { Text(group, style = MaterialTheme.typography.titleMedium) }
                items(entries, key = { "flag:${it.flag.param.key}" }) { entry ->
                    val param = entry.flag.param
                    FlagRow(
                        param = param,
                        reading = entry,
                        default = values.defaultValue(param),
                        editable = writable && entry.reading.source != Source.FORCED,
                        enabled = !pending,
                        onSave = { write("Couldn't save ${param.key}.") { values.saveOverride(param, it) } },
                        onReset = { write("Couldn't reset ${param.key}.") { values.resetOverride(param) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun FlagRow(
    param: ConfigParam<*>,
    reading: FlagReading,
    default: Any,
    editable: Boolean,
    enabled: Boolean,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
) {
    val current = reading.reading.value
    var editing by remember { mutableStateOf(false) }
    if (editing && editable) {
        EditOverride(
            param = param,
            current = current,
            enabled = enabled,
            onDismiss = { editing = false },
            onSave = {
                editing = false
                onSave(it)
            },
        )
    }
    Card(Modifier.fillMaxWidth().testTag("featured-flag:${param.key}")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(param.key, style = MaterialTheme.typography.titleSmall)
            Text("${current.displayValue()} · ${reading.reading.source.name.label()}", style = MaterialTheme.typography.bodyLarge)
            Text("Build default ${default.displayValue()}", style = MaterialTheme.typography.bodyMedium)
            if (default != param.defaultValue) {
                Text("Base default ${param.defaultValue.displayValue()}", style = MaterialTheme.typography.bodyMedium)
            }
            param.remoteKey?.let {
                val status = reading.reading.candidate
                Text("Remote key $it · ${status.label()}", style = MaterialTheme.typography.bodyMedium)
            }
            if (editable) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (current is Boolean) {
                        Switch(
                            checked = current,
                            onCheckedChange = { onSave(it.toString()) },
                            modifier = Modifier.semantics { contentDescription = "Override ${param.key}" },
                            enabled = enabled,
                        )
                    } else {
                        TextButton({ editing = true }, enabled = enabled) { Text("Edit override") }
                    }
                    if (reading.overridden) {
                        TextButton(onReset, enabled = enabled) { Text("Reset override") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditOverride(
    param: ConfigParam<*>,
    current: Any,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember { mutableStateOf(current.toString()) }
    val valid = param.parseOverride(input) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 24.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(param.key) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Override value") },
                supportingText = if (valid) null else ({ Text("Enter a valid ${current.typeLabel()}.") }),
                isError = !valid,
                singleLine = current !is String,
                maxLines = if (current is String) 4 else 1,
            )
        },
        confirmButton = { TextButton({ onSave(input) }, enabled = valid && enabled) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private fun String.label(): String = lowercase().replaceFirstChar { it.uppercase() }

private fun CandidateStatus.label(): String = if (this == CandidateStatus.UNUSED) "not evaluated" else name.lowercase()

private fun Any.displayValue(): String = if (this == "") "(empty string)" else toString()

private fun Any.typeLabel(): String =
    when (this) {
        is Int -> "32-bit integer"
        is Long -> "64-bit integer"
        else -> "finite number"
    }

private suspend fun <T : Any> ConfigValues.saveOverride(
    param: ConfigParam<T>,
    input: String,
) {
    override(param, requireNotNull(param.parseOverride(input)))
}
