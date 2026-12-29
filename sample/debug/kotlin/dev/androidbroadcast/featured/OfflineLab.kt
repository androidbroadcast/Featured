@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.inspector.InspectorCommand
import dev.androidbroadcast.featured.inspector.InspectorHost
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class Scenario(
    val label: String,
) {
    Recovery("42 → fail once → 70"),
    Missing("Missing"),
    Invalid("Invalid"),
    Startup("Startup failure"),
    Staged("Fetch then activate"),
}

/** A fresh instance belongs to one simulated account. There is no SDK, disk store or retry loop. */
internal class OfflineProvider(
    val scenario: Scenario,
) : RemoteConfig {
    private val lock = Mutex()
    private var fail = scenario == Scenario.Recovery
    private var staged = false
    var calls: Int = 0
        private set
    val notifications = MutableStateFlow<PendingUpdate?>(if (scenario == Scenario.Staged) PendingUpdate(null) else null)
    override val active =
        MutableStateFlow<RemoteValues>(
            activeValues(
                when (scenario) {
                    Scenario.Missing, Scenario.Startup -> emptyMap()
                    Scenario.Invalid -> mapOf("size" to "invalid")
                    else -> mapOf("size" to "42")
                },
            ),
        )

    override suspend fun initialize() {
        check(scenario != Scenario.Startup) { "Simulated initialization failure" }
    }

    override suspend fun refresh(): UpdateResult =
        lock.withLock {
            calls++
            if (fail) {
                fail = false
                UpdateResult.Failure(IllegalStateException("Simulated refresh failure"))
            } else {
                publish()
            }
        }

    override suspend fun fetch(): UpdateResult =
        lock.withLock {
            calls++
            staged = true
            UpdateResult.Success
        }

    override suspend fun activate(): UpdateResult =
        lock.withLock {
            calls++
            if (staged) publish() else UpdateResult.NoChanges
        }

    private fun publish(): UpdateResult {
        staged = false
        notifications.value = null
        if (active.value["size"] == "70") return UpdateResult.NoChanges
        active.value = activeValues(mapOf("size" to "70"))
        return UpdateResult.Success
    }
}

@Composable
internal fun OfflineLab(modifier: Modifier) {
    var provider by remember { mutableStateOf(OfflineProvider(Scenario.Recovery)) }
    Column(modifier) {
        Text(
            "SIMULATED · checkout.limit · ${provider.scenario.label}",
            Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.error,
        )
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ provider = OfflineProvider(provider.scenario) }) { Text("Reset simulation") }
            for (scenario in Scenario.entries) {
                TextButton({ provider = OfflineProvider(scenario) }) { Text(scenario.label) }
            }
        }
        key(provider) {
            var host by remember { mutableStateOf<InspectorHost?>(null) }
            val selected = provider
            LaunchedEffect(selected) {
                Featured.create { provider(selected) }.use { session ->
                    host =
                        InspectorHost(
                            session = session,
                            providerName = "SIMULATED · ${selected.scenario.label}",
                            commands = InspectorCommand.entries.toSet(),
                            pending = selected.notifications,
                            historyLimit = 30,
                        )
                    awaitCancellation()
                }
            }
            host?.let { FeatureFlagsDebugScreen(checkNotNull(it.session).configValues, Modifier.weight(1f), host = it) }
        }
    }
}
