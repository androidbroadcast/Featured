@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)
@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured.inspector

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.overrides.canOverride
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.overrides.resetOverrides
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmSynthetic
import kotlin.native.HiddenFromObjC

/**
 * Shows one searchable section per feature in [groups]. Select a row for live resolution
 * details. A session with a FeaturedOverrides store can edit and reset non-forced values.
 * Embed this screen under a Material theme in a debug or internal build. In an edge-to-edge
 * window, leave the insets to the screen or consume them in the host's own layout.
 */
@Composable
public fun FeatureFlagsDebugScreen(
    configValues: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    modifier: Modifier = Modifier,
) {
    FeatureFlagsDebugScreen(configValues, groups, modifier, allowOverrides = true)
}

/** Entry point for previously generated catalogs without source names. */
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
    FeatureFlagsDebugScreen(configValues, groups, modifier, allowOverrides, emptyMap())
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
    declarations: Map<String, InspectorDeclaration>,
) {
    val flags = remember(groups, declarations) { inspectorFlags(groups, declarations) }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var overridesOnly by rememberSaveable { mutableStateOf(false) }
    val filter =
        remember(query, group, overridesOnly, flags) {
            InspectorFilter(query, group?.takeIf { name -> flags.any { it.group == name } }, overridesOnly)
        }
    // Preserve the search, but never carry readings, drafts or confirmations to another session.
    key(configValues, flags, allowOverrides) {
        val scope = rememberCoroutineScope()
        val state = remember { InspectorState(configValues, allowOverrides, scope) }
        val params = remember { flags.map { it.param } }
        val initial = remember { configValues.inspectAll(params) }
        val readings by remember { configValues.observeInspections(params) }.collectAsState(initial)
        val rows = remember(readings) { flags.zip(readings, ::FlagReading) }
        val overrides = remember(rows) { rows.filter { it.overridden } }
        val selected = state.selectedKey?.let { key -> rows.firstOrNull { it.flag.param.key == key } }

        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val layout =
                when {
                    maxHeight >= 420.dp -> FlagListLayout.Full
                    maxHeight < 160.dp && maxWidth >= 500.dp -> FlagListLayout.InlineResults
                    maxWidth >= 640.dp -> FlagListLayout.InlineFilters
                    else -> FlagListLayout.Compact
                }
            val split = maxWidth >= 760.dp && layout == FlagListLayout.Full
            Row(
                Modifier.widthIn(max = if (split && selected != null) 1180.dp else 760.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FlagList(
                    rows = rows,
                    filter = filter,
                    onFilterChange = {
                        query = it.query
                        group = it.group
                        overridesOnly = it.overridesOnly
                        state.selectedKey = null
                    },
                    overrideCount = overrides.size,
                    layout = layout,
                    state = state,
                    modifier = Modifier.weight(1f),
                )
                if (split && selected != null) {
                    FlagDetails(
                        selected,
                        state,
                        Modifier
                            .weight(1f)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                    )
                }
            }
            if (!split && selected != null) {
                Dialog(
                    onDismissRequest = { state.selectedKey = null },
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Box(Modifier.padding(16.dp).widthIn(max = 520.dp)) {
                        FlagDetails(selected, state, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        InspectorDialogs(state, overrides)
    }
}

@Composable
private fun InspectorDialogs(
    state: InspectorState,
    overrides: List<FlagReading>,
) {
    val editing = state.editing
    val error = state.failure
    when {
        editing != null -> {
            EditOverride(editing, state)
        }

        error != null -> {
            AlertDialog(
                onDismissRequest = { state.failure = null },
                title = { Text("Override failed") },
                text = { Text(error) },
                confirmButton = { TextButton({ state.failure = null }) { Text("Close") } },
            )
        }

        state.confirmReset -> {
            AlertDialog(
                onDismissRequest = { state.confirmReset = false },
                title = { Text(if (overrides.size == 1) "Reset 1 override?" else "Reset ${overrides.size} overrides?") },
                text = {
                    Text(
                        "Remove local overrides across all connected features, including hidden flags. " +
                            "Each account will use its current remote values or build defaults according to the flag rules.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { state.resetAll(overrides) },
                        enabled = overrides.isNotEmpty(),
                    ) { Text("Reset") }
                },
                dismissButton = { TextButton({ state.confirmReset = false }) { Text("Cancel") } },
            )
        }
    }
}

internal class InspectorState(
    val values: ConfigValues,
    allowOverrides: Boolean,
    private val scope: CoroutineScope,
) {
    val readOnlyReason: String? =
        when {
            !allowOverrides -> "Read only. This profile disables overrides."
            !values.canOverride -> "Read only. This session has no FeaturedOverrides store."
            else -> null
        }
    var selectedKey by mutableStateOf<String?>(null)
    var editing by mutableStateOf<FlagReading?>(null)
    var confirmReset by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
    var pending by mutableStateOf(false)
        private set

    fun canEdit(row: FlagReading): Boolean = readOnlyReason == null && !row.forced

    fun save(
        param: ConfigParam<*>,
        input: String,
    ) {
        write("Couldn't save ${param.key}.") {
            saveTyped(param, input)
            editing = null
        }
    }

    private suspend fun <T : Any> saveTyped(
        param: ConfigParam<T>,
        input: String,
    ) {
        values.override(param, requireNotNull(param.parseOverride(input)))
    }

    fun reset(param: ConfigParam<*>) {
        write("Couldn't reset ${param.key}.") { values.resetOverride(param) }
    }

    fun resetAll(overrides: List<FlagReading>) {
        confirmReset = false
        write("Couldn't finish resetting overrides.") {
            values.resetOverrides(overrides.map { it.flag.param })
        }
    }

    private fun write(
        failureMessage: String,
        operation: suspend () -> Unit,
    ) {
        if (readOnlyReason != null || pending) return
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
}
