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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.remoteKey
import dev.androidbroadcast.featured.resolverPolicy

@Composable
internal fun FlagDetails(
    row: FlagReading,
    state: InspectorState,
    modifier: Modifier,
) {
    val flag = row.flag
    val param = flag.param
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        modifier.testTag("featured-details:${param.key}"),
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 2.dp,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Flag details",
                    Modifier.weight(1f).semantics { heading() },
                    style = typography.titleMedium,
                    color = colors.primary,
                )
                CloseButton("Close details") { state.selectedKey = null }
            }
            key(param) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(param.key, style = typography.headlineSmall, fontWeight = FontWeight.Medium)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.primary.copy(alpha = 0.09f),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Current value", Modifier.weight(1f), style = typography.labelLarge)
                                        Text(row.reading.source.label, style = typography.labelLarge, color = colors.primary)
                                    }
                                    Text(
                                        row.reading.value.displayValue(),
                                        Modifier.testTag("featured-current"),
                                        style = typography.titleLarge,
                                    )
                                }
                            }
                            if (row.forced) {
                                Text("Locked by this build. Local overrides have no effect.", style = typography.bodyMedium)
                            } else if (state.readOnlyReason != null) {
                                Text(state.readOnlyReason, style = typography.bodyMedium)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({
                                    try {
                                        state.host.preferences.pin(row.key)
                                    } catch (_: Exception) {
                                        state.failure = "Couldn't save the favorite. Check preferences and retry."
                                    }
                                }) { Text(if (row.favorite) "Unpin favorite" else "Pin favorite") }
                                if (state.host.reports.fields
                                        .isNotEmpty()
                                ) {
                                    TextButton({ state.preview = row.report(state.host.reports) }) { Text("Preview report") }
                                }
                            }
                            Detail("Feature", flag.group)
                            Detail("Type", flag.type)
                            flag.declaration?.description?.let { Detail("Description", it) }
                            Section("Resolution")
                            Text(row.explanation(), Modifier.testTag("featured-explanation"))
                            if (row.overridden) {
                                Detail("After reset", "${row.automatic.value.displayValue()} · ${row.automatic.source.label}")
                            }
                            if (state.editor.writable || row.overridden) Text(state.storageScope, style = typography.bodySmall)
                            Detail("Resolver", param.resolverPolicy().name)
                            Detail("Build default", row.buildDefault.displayValue())
                            Detail("Base default", param.defaultValue.displayValue())
                            Detail("Remote key", param.remoteKey ?: "None")
                            if (param.remoteKey != null) {
                                Detail("Candidate", row.reading.candidate.label)
                                if (row.overridden) Detail("Auto candidate", row.status.label)
                                row.candidateValue?.let { Detail("Typed candidate", it.displayValue()) }
                                TextButton({
                                    state.filterBy(InspectorFilter(remoteKey = param.remoteKey))
                                }) { Text("Show all with this remote key") }
                            } else {
                                Text("No remote key in this build.", style = typography.bodySmall)
                            }
                            if (state.editor.writable) {
                                TextButton({ state.reviewReset(flag.group) }, enabled = !state.pending) { Text("Reset group") }
                            }
                            flag.declaration?.let {
                                Section("Declaration")
                                it.output?.let { output -> Detail("Output", output) }
                                it.profile?.let { profile -> Detail("Profile", profile) }
                                it.origin?.let { origin -> Detail("Rule", origin) }
                                Detail("Property", it.path.substringAfterLast('.'))
                                Detail("Getter", "${it.getter}()")
                                val packageName = it.path.substringBeforeLast('.').substringBeforeLast('.', "")
                                if (packageName.isNotEmpty()) Detail("Package", packageName)
                            }
                        }
                    }
                }
            }
            if (state.canEdit(row)) {
                HorizontalDivider()
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (row.overridden) {
                        TextButton({ state.reset(param) }, enabled = !state.pending) { Text("Reset override") }
                    }
                    Button({ state.editing = row }, enabled = !state.pending) { Text("Edit override") }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider()
    Text(title, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Detail(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(.42f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(.58f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun EditOverride(
    row: FlagReading,
    state: InspectorState,
) {
    val param = row.flag.param
    val current = row.reading.value
    var input by remember(param) { mutableStateOf(current.toString()) }
    var auto by remember(param) { mutableStateOf(current is Boolean && !row.overridden) }
    val valid = auto || param.parseOverride(input) != null

    fun dismiss() {
        if (!state.pending) {
            state.editing = null
            state.failure = null
        }
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Edit override") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("${param.key} · ${row.flag.type}", style = MaterialTheme.typography.titleSmall)
                if (current is Boolean) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((label, value) in listOf("Auto" to null, "On" to "true", "Off" to "false")) {
                            FilterChip(
                                selected = if (value == null) auto else !auto && value == input,
                                onClick = {
                                    auto = value == null
                                    if (value != null) input = value
                                },
                                label = { Text(label) },
                                enabled = !state.pending,
                            )
                        }
                    }
                    Text("Auto follows the resolver. On and Off store an explicit value.")
                } else {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Override value") },
                        supportingText = if (valid) null else ({ Text("Enter a valid ${current.typeLabel()}.") }),
                        isError = !valid,
                        enabled = !state.pending,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        singleLine = current !is String,
                        maxLines = if (current is String) 4 else 1,
                    )
                }
                state.failure?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                { state.save(param, input.takeUnless { auto }) },
                enabled = valid && !state.pending,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(::dismiss, enabled = !state.pending) { Text("Cancel") } },
    )
}

internal val Source.label: String get() = name.lowercase().replaceFirstChar { it.uppercase() }

private val CandidateStatus.label: String
    get() =
        when (this) {
            CandidateStatus.UNUSED -> "Not evaluated"
            else -> name.lowercase().replaceFirstChar { it.uppercase() }
        }

internal fun Any.displayValue(): String = if (this == "") "(empty string)" else toString()

internal fun Any.preview(): String {
    val value = displayValue()
    val preview = value.take(24).replace('\n', ' ').replace('\r', ' ')
    return if (value.length > preview.length) "$preview…" else preview
}

private fun Any.typeLabel(): String =
    when (this) {
        is Int -> "32-bit integer"
        is Long -> "64-bit integer"
        else -> "finite number"
    }
