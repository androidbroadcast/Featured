@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.overrides

@Composable
internal fun DebugSampleApp(
    storage: FeaturedOverrides,
    supplied: Featured? = null,
    onFrame: (Boolean, Int) -> Unit = { _, _ -> },
) {
    SampleApp(
        supplied = supplied,
        configure = { overrides(storage) },
        onFrame = onFrame,
        tools = ::FlagInspector,
    )
}

@Composable
private fun FlagInspector(values: ConfigValues) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Inspect feature flags") }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding()) {
                    TextButton({ open = false }) { Text("Close inspector") }
                    FeatureFlagsDebugScreen(values, Modifier.weight(1f))
                }
            }
        }
    }
}
