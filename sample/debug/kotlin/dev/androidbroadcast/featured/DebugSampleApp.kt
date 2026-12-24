@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.overrides

@Composable
internal fun DebugSampleApp(
    storage: FeaturedOverrides,
    supplied: Featured? = null,
    inspectorProperties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    onFrame: (Boolean, Int) -> Unit = { _, _ -> },
) {
    SampleApp(
        supplied = supplied,
        configure = { overrides(storage) },
        onFrame = onFrame,
        tools = { FlagInspector(it, inspectorProperties) },
    )
}

@Composable
private fun FlagInspector(
    values: ConfigValues,
    properties: DialogProperties,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Inspect feature flags") }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = properties) {
            Surface(Modifier.fillMaxSize().testTag("inspector-window")) {
                BoxWithConstraints(
                    Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .imePadding(),
                ) {
                    // A landscape keyboard can leave less room than the close button and search field need.
                    val showClose = maxHeight >= 128.dp || WindowInsets.ime.getBottom(LocalDensity.current) == 0
                    Column {
                        if (showClose) TextButton({ open = false }) { Text("Close inspector") }
                        FeatureFlagsDebugScreen(values, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
