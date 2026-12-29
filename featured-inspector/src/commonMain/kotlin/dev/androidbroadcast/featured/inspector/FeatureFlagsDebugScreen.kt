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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.overrides.OverrideAccess
import dev.androidbroadcast.featured.overrides.OverrideConflict
import dev.androidbroadcast.featured.overrides.OverrideEditor
import dev.androidbroadcast.featured.overrides.OverridePlan
import dev.androidbroadcast.featured.overrides.OverrideWriteFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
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

/** An explicit host supplies optional QA controls for one session. */
@Composable
public fun FeatureFlagsDebugScreen(
    configValues: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    host: InspectorHost,
    modifier: Modifier = Modifier,
) {
    FeatureFlagsDebugScreen(configValues, groups, modifier, true, emptyMap(), host)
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
    FeatureFlagsDebugScreen(configValues, groups, modifier, allowOverrides, declarations, null)
}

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
    host: InspectorHost?,
) {
    val flags = remember(groups, declarations) { inspectorFlags(groups, declarations) }
    val filter = rememberSaveable(configValues, stateSaver = filterSaver) { mutableStateOf(InspectorFilter()) }
    // Nothing from an earlier account may be used for a confirmation, copy or command.
    key(configValues, flags, allowOverrides, host) {
        val scope = rememberCoroutineScope()
        val state = remember { InspectorState(configValues, groups, flags, allowOverrides, scope, host ?: InspectorHost(), filter) }
        InspectorContent(state, flags, modifier)
    }
}

@Composable
private fun InspectorContent(
    state: InspectorState,
    flags: List<InspectorFlag>,
    modifier: Modifier,
) {
    val frame by state.frames.collectAsState(state.initial)
    if (state.closed) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("This session is closed. Open the inspector for the current account.")
        }
        return
    }
    val favorites by state.host.preferences.favoriteKeys
        .collectAsState()
    val rows =
        remember(frame, favorites) {
            flags.mapIndexed { index, flag ->
                flag.reading(frame.rows[index], state.values.defaultValue(flag.param), flag.param.key in favorites)
            }
        }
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
                filter = state.filter,
                onFilterChange = state::filterBy,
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
    InspectorDialogs(state, rows, frame)
}

@Composable
private fun InspectorDialogs(
    state: InspectorState,
    rows: List<FlagReading>,
    frame: dev.androidbroadcast.featured.DiagnosticFrame,
) {
    state.panel?.let { InspectorTools(state, rows, frame, it) }
    state.preview?.let { CopyPreview(it) { state.preview = null } }
    val editing = state.editing
    val error = state.failure
    val review = state.review
    when {
        editing != null -> {
            EditOverride(editing, state)
        }

        error != null -> {
            AlertDialog(
                onDismissRequest = { state.failure = null },
                title = { Text("Action failed") },
                text = { Text(error) },
                confirmButton = { TextButton({ state.failure = null }) { Text("Close") } },
            )
        }

        review != null -> {
            ReviewDialog(review, rows, state)
        }
    }
}

private val filterSaver =
    listSaver<InspectorFilter, Any?>(
        save = { listOf(it.query, it.group, it.overridesOnly, it.different, it.problem?.name, it.favoritesOnly, it.remoteKey) },
        restore = {
            InspectorFilter(
                it[0] as String,
                it[1] as String?,
                it[2] as Boolean,
                it[3] as Boolean,
                (it[4] as String?)?.let(CandidateStatus::valueOf),
                it[5] as Boolean,
                it[6] as String?,
            )
        },
    )

internal data class Review(
    val plan: OverridePlan,
    val group: String? = null,
    val preset: Boolean = false,
)

internal class InspectorState(
    val values: ConfigValues,
    groups: Map<String, ConfigGroup<*>>,
    flags: List<InspectorFlag>,
    allowOverrides: Boolean,
    private val scope: CoroutineScope,
    val host: InspectorHost,
    savedFilter: MutableState<InspectorFilter> = mutableStateOf(InspectorFilter()),
) {
    init {
        require(host.session == null || host.session.configValues === values) { "Inspector host belongs to another session" }
    }

    val editor = OverrideEditor(values, groups, allowOverrides)
    val readOnlyReason: String? =
        when (editor.access) {
            OverrideAccess.Disabled -> "Read only. This profile disables overrides."
            OverrideAccess.NoStore -> "Read only. This session has no FeaturedOverrides store."
            else -> null
        }
    val storageScope =
        when (editor.access) {
            OverrideAccess.File -> "Shared by accounts using this store. Saved on this installation across restarts."
            OverrideAccess.Custom -> "Shared by accounts using this store. Restart persistence unknown."
            else -> "Storage scope unknown."
        }
    private val params = flags.map { it.param }
    val initial = values.diagnosticFrame(params)
    val provider = ProviderControl(host, initial.connected)
    val history = InspectorHistory(values, flags, host.historyLimit).apply { observe(initial) }
    private var command: Job? = null
    private var edit: Job? = null
    var closed by mutableStateOf(false)
        private set
    val frames =
        values.observeDiagnostics(params).onEach(history::observe).onCompletion {
            command?.cancel()
            edit?.cancel()
            closed = true
            selectedKey = null
            editing = null
            review = null
            preview = null
            panel = null
            first = null
            second = null
            history.clear()
        }
    var selectedKey by mutableStateOf<String?>(null)
    var editing by mutableStateOf<FlagReading?>(null)
    var review by mutableStateOf<Review?>(null)
    var preview by mutableStateOf<String?>(null)
    var panel by mutableStateOf<Panel?>(null)
    var first by mutableStateOf<Capture?>(null)
    var second by mutableStateOf<Capture?>(null)
    var failure by mutableStateOf<String?>(null)
    var filter by savedFilter
        private set
    var pending by mutableStateOf(false)
        private set
    private var lastKeys: Set<String> = emptySet()

    fun filterBy(newFilter: InspectorFilter) {
        filter = newFilter
        selectedKey = null
    }

    fun canEdit(row: FlagReading): Boolean = !closed && editor.writable && !row.forced

    fun save(
        param: ConfigParam<*>,
        input: String?,
    ) {
        write("Couldn't save ${param.key}.", Cause.Edit, setOf(param.key)) {
            editor.set(param.key, input)
            editing = null
        }
    }

    fun reset(param: ConfigParam<*>) = save(param, null)

    fun reviewReset(group: String? = null) {
        if (closed || !editor.writable || pending) return
        try {
            review = Review(editor.previewReset(group), group)
        } catch (_: IllegalStateException) {
            failure = "The session is no longer available. Open the inspector for the current account."
        }
    }

    fun confirm(change: Review) {
        if (review !== change || pending) return
        review = null
        write("Couldn't finish saving overrides.", if (change.preset) Cause.Preset else Cause.Reset, change.plan.entries.keys) {
            editor.apply(change.plan)
            panel = null
        }
    }

    fun undo() {
        write("Couldn't undo this change.", Cause.Undo, lastKeys) { editor.undo() }
    }

    fun execute(action: InspectorCommand) {
        if (closed || command?.isActive == true || pending) return
        command =
            scope.launch {
                val cause =
                    when (action) {
                        InspectorCommand.Refresh -> Cause.Refresh
                        InspectorCommand.Activate -> Cause.Activate
                        InspectorCommand.Fetch -> Cause.Unknown
                    }
                history.track(cause) { provider.run(action) == Outcome.Success && cause != Cause.Unknown }
            }
    }

    fun cancelCommand() {
        command?.cancel()
    }

    private fun write(
        failureMessage: String,
        cause: Cause,
        keys: Set<String>,
        operation: suspend () -> Unit,
    ) {
        if (closed || !editor.writable || pending) return
        pending = true
        failure = null
        edit =
            scope.launch {
                try {
                    history.track(cause, keys) {
                        operation()
                        true
                    }
                    lastKeys = keys
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: OverrideConflict) {
                    failure = error.message
                } catch (error: OverrideWriteFailure) {
                    val completed = error.appliedKeys.takeIf { it.isNotEmpty() }?.joinToString()
                    failure = "$failureMessage " + (completed?.let { "Saved · $it. " } ?: "") + "Check storage and retry."
                } catch (_: Exception) {
                    failure = "$failureMessage Check the value and reopen the session."
                } finally {
                    pending = false
                }
            }
    }
}
