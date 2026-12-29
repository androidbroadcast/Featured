@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.inspector.InspectorCommand
import dev.androidbroadcast.featured.inspector.InspectorHost
import dev.androidbroadcast.featured.inspector.InspectorPreferences
import dev.androidbroadcast.featured.inspector.ReportPolicy
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.overrides

@Composable
internal fun DebugSampleApp(
    storage: FeaturedOverrides,
    supplied: Featured? = null,
    inspectorProperties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    onFrame: (Boolean, Int) -> Unit = { _, _ -> },
) {
    val preferences = remember(storage) { InspectorPreferences() }
    SampleApp(
        supplied = supplied,
        configure = { overrides(storage) },
        onFrame = onFrame,
        tools = { FlagInspector(it, inspectorProperties, preferences, demo = supplied == null) },
    )
}

@Composable
private fun FlagInspector(
    session: Featured,
    properties: DialogProperties,
    preferences: InspectorPreferences,
    demo: Boolean,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Inspect feature flags") }
    if (open) {
        var simulation by remember(session) { mutableStateOf(false) }
        val host =
            remember(session, preferences) {
                InspectorHost(
                    session = session,
                    providerName = if (demo) "Checkout lab · offline demo" else null,
                    commands = if (demo) InspectorCommand.entries.toSet() else emptySet(),
                    historyLimit = 100,
                    reports = ReportPolicy(allowValues = setOf("checkout.enabled", "checkout.limit", "promo.banner")),
                    preferences = preferences,
                )
            }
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
                        if (showClose) {
                            Row {
                                TextButton({ open = false }) { Text("Close inspector") }
                                TextButton({ simulation = !simulation }) { Text(if (simulation) "Exit simulation" else "Offline lab") }
                            }
                        }
                        if (simulation) {
                            OfflineLab(Modifier.weight(1f))
                        } else {
                            FeatureFlagsDebugScreen(session.configValues, Modifier.weight(1f), host = host)
                        }
                    }
                }
            }
        }
    }
}
