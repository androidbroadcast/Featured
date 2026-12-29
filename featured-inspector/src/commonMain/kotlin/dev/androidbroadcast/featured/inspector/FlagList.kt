@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured.inspector

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class FlagListLayout { Full, Compact, InlineFilters, InlineResults }

@Composable
internal fun FlagList(
    rows: List<FlagReading>,
    filter: InspectorFilter,
    onFilterChange: (InspectorFilter) -> Unit,
    overrideCount: Int,
    layout: FlagListLayout,
    state: InspectorState,
    modifier: Modifier,
) {
    val groups = remember(rows) { rows.groupingBy { it.flag.group }.eachCount() }
    val visible = remember(rows, filter) { rows.filter(filter::matches).groupBy { it.flag.group } }
    val resultCount = visible.values.sumOf { it.size }
    val focus = LocalFocusManager.current
    val canReset = state.readOnlyReason == null && overrideCount > 0
    val canUndo by state.editor.canUndo.collectAsState()
    var collapsed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val short = layout != FlagListLayout.Full
    val inlineResults = layout == FlagListLayout.InlineResults

    @Composable
    fun Results(bounds: Modifier) {
        // New searches start at the first match, without resetting scroll on value changes.
        key(filter) {
            LazyColumn(bounds.testTag("featured-list")) {
                if (short && !inlineResults) {
                    item {
                        state.readOnlyReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        if (layout == FlagListLayout.Compact) {
                            Filters(groups, filter, onFilterChange, overrideCount, Modifier.fillMaxWidth())
                        }
                    }
                }
                if (visible.isEmpty()) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = if (inlineResults) 4.dp else 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(if (rows.isEmpty()) "No flag groups connected." else "No flags match the current filters.")
                            if (rows.isNotEmpty()) {
                                TextButton({ onFilterChange(InspectorFilter()) }) { Text("Clear filters") }
                            }
                        }
                    }
                }
                visible.forEach { (group, entries) ->
                    val expanded = filter.active || group !in collapsed
                    item(key = "group:$group") {
                        if (inlineResults && filter.active) {
                            Text(
                                group,
                                Modifier.semantics { heading() },
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            GroupHeader(group, entries.size, expanded, collapsible = !filter.active) {
                                collapsed = if (expanded) collapsed + group else collapsed - group
                            }
                        }
                    }
                    if (expanded) {
                        items(entries, key = { "flag:${it.flag.param.key}" }) { entry ->
                            FlagRow(entry, state)
                        }
                    }
                }
                if (inlineResults) {
                    item {
                        state.readOnlyReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Filters(groups, filter, onFilterChange, overrideCount, Modifier.fillMaxWidth())
                        if (canReset) ResetButton(state)
                        TextButton({ state.panel = Panel.Filters }) { Text("Tools") }
                    }
                }
                // Let rows scroll behind the system bar, with room to bring the last one fully into view.
                item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing)) }
            }
        }
    }

    Column(modifier.padding(horizontal = 16.dp)) {
        if (!short) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Feature flags",
                        Modifier.weight(1f, fill = false).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        if (resultCount == rows.size) "${rows.size}" else "$resultCount / ${rows.size}",
                        Modifier
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                TextButton({ state.panel = Panel.Filters }) { Text("Tools") }
                if (canReset) ResetButton(state)
            }
            state.readOnlyReason?.let {
                Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = if (short && !inlineResults) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = filter.query,
                onValueChange = { onFilterChange(filter.copy(query = it)) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                label = { Text("Search flags") },
                leadingIcon = { SearchIcon() },
                trailingIcon = {
                    if (filter.query.isNotEmpty()) {
                        CloseButton("Clear search") { onFilterChange(filter.copy(query = "")) }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                singleLine = true,
            )
            if (inlineResults) {
                Results(Modifier.weight(1.2f))
            } else {
                if (layout == FlagListLayout.InlineFilters) {
                    Filters(groups, filter, onFilterChange, overrideCount, Modifier.widthIn(max = 320.dp))
                }
                if (short) {
                    TextButton({ state.panel = Panel.Filters }) { Text("Tools") }
                    if (canReset) ResetButton(state)
                }
            }
        }
        if (!short) {
            Filters(groups, filter, onFilterChange, overrideCount, Modifier.fillMaxWidth())
            if (canUndo || filter.additional.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        filter.additional,
                        Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (filter.active && visible.isNotEmpty()) {
                        TextButton({ onFilterChange(InspectorFilter()) }) { Text("Clear filters") }
                    }
                    if (canUndo) TextButton(state::undo, enabled = !state.pending) { Text("Undo") }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (!inlineResults) Results(Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun ResetButton(state: InspectorState) {
    TextButton({ state.reviewReset() }, enabled = !state.pending) { Text("Reset all") }
}

@Composable
private fun Filters(
    groups: Map<String, Int>,
    filter: InspectorFilter,
    onChange: (InspectorFilter) -> Unit,
    overrideCount: Int,
    modifier: Modifier,
) {
    Row(modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (groups.size > 1) {
            Box(Modifier.weight(1f, fill = false)) {
                GroupFilter(groups, filter.group) { onChange(filter.copy(group = it)) }
            }
        }
        FilterChip(
            selected = filter.overridesOnly,
            onClick = { onChange(filter.copy(overridesOnly = !filter.overridesOnly)) },
            label = { Text("Overrides only") },
            trailingIcon = { Text("$overrideCount", style = MaterialTheme.typography.labelMedium) },
        )
    }
}

@Composable
private fun GroupFilter(
    groups: Map<String, Int>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    FilterChip(
        selected = selected != null,
        onClick = { open = true },
        modifier = Modifier.testTag("featured-features"),
        label = { Text(selected ?: "All features", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Chevron(expanded = true) },
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(max = 320.dp)) {
        DropdownMenuItem(text = { Text("All features") }, onClick = {
            open = false
            onSelect(null)
        })
        groups.forEach { (group, count) ->
            DropdownMenuItem(
                text = { Text(group) },
                trailingIcon = { Text("$count") },
                modifier = Modifier.testTag("featured-feature:$group"),
                onClick = {
                    open = false
                    onSelect(group)
                },
            )
        }
    }
}

@Composable
private fun GroupHeader(
    group: String,
    count: Int,
    expanded: Boolean,
    collapsible: Boolean,
    onToggle: () -> Unit,
) {
    val action =
        if (collapsible) {
            Modifier.clickable(role = Role.Button, onClick = onToggle).semantics {
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            }
        } else {
            Modifier
        }
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("featured-group:$group")
            .then(action)
            .semantics { heading() }
            .padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (collapsible) Chevron(expanded)
        Text(group, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun FlagRow(
    row: FlagReading,
    state: InspectorState,
) {
    val param = row.flag.param
    val current = row.reading.value
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val selected = state.selectedKey == param.key
    val background =
        when {
            selected -> colors.primary.copy(alpha = 0.12f)
            row.overridden -> colors.primary.copy(alpha = 0.06f)
            else -> colors.surface
        }
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("featured-flag:${param.key}")
            .background(background)
            .clickable(onClickLabel = "Show flag details") {
                focus.clearFocus()
                state.selectedKey = param.key
            }.padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(param.key, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.favorite) Text("★ Favorite", style = MaterialTheme.typography.labelSmall, color = colors.primary)
            val preview = current.preview()
            val source = row.reading.source.label
            // A long value can shrink, but its source should stay visible.
            Row(Modifier.clearAndSetSemantics { text = AnnotatedString("$preview · $source") }) {
                Text(
                    preview,
                    Modifier.weight(1f, fill = false),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    " · $source",
                    color = if (row.overridden) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (row.forced) {
            Text("Locked", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        } else if (state.canEdit(row)) {
            if (current is Boolean) {
                Switch(
                    checked = current,
                    onCheckedChange = { state.save(param, it.toString()) },
                    modifier = Modifier.semantics { contentDescription = "Override ${param.key}" },
                    enabled = !state.pending,
                )
            } else {
                IconButton(
                    onClick = {
                        focus.clearFocus()
                        state.editing = row
                    },
                    modifier =
                        Modifier
                            .testTag("featured-edit:${param.key}")
                            .semantics { contentDescription = "Edit override for ${param.key}" },
                    enabled = !state.pending,
                ) { EditIcon() }
            }
        }
        Chevron(expanded = false)
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
}

@Composable
private fun Chevron(expanded: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(16.dp).rotate(if (expanded) 90f else 0f)) {
        val x = size.width
        val tip = Offset(x * .65f, x * .5f)
        for (y in listOf(.25f, .75f)) drawLine(color, Offset(x * .4f, x * y), tip, 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun SearchIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        val x = size.width
        drawCircle(color, x * .31f, Offset(x * .42f, x * .42f), style = Stroke(2.dp.toPx()))
        drawLine(color, Offset(x * .65f, x * .65f), Offset(x * .9f, x * .9f), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun EditIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val x = size.width
        drawLine(color, Offset(x * .22f, x * .78f), Offset(x * .76f, x * .24f), x * .19f)
        drawLine(color, Offset(x * .82f, x * .18f), Offset(x * .9f, x * .1f), x * .19f)
        drawLine(color, Offset(x * .11f, x * .89f), Offset(x * .18f, x * .82f), x * .1f)
    }
}

@Composable
internal fun CloseButton(
    label: String,
    onClose: () -> Unit,
) {
    IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = label }) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(18.dp)) {
            val x = size.width
            for (p in listOf(.16f, .84f)) {
                drawLine(color, Offset(x * p, x * .16f), Offset(x * (1f - p), x * .84f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
