@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.androidbroadcast.featured.compose.collectAsState
import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import dev.androidbroadcast.featured.sample.checkout.getMaxItems
import dev.androidbroadcast.featured.sample.promotions.PromotionsFlags
import dev.androidbroadcast.featured.sample.ui.UiFlags
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private class DemoRemote(
    private val second: Boolean,
) : RemoteConfig {
    private val initial = if (second) mapOf("size" to "70", "checkout_enabled" to "true") else emptyMap()
    override val active = MutableStateFlow<RemoteValues>(activeValues(initial))
    private val lock = Mutex()
    private var next = true
    private var pending: Boolean? = null

    override suspend fun fetch(): UpdateResult =
        lock.withLock {
            pending = next
            UpdateResult.Success
        }

    override suspend fun activate(): UpdateResult =
        lock.withLock {
            val enabled = pending ?: return@withLock UpdateResult.NoChanges
            pending = null
            next = !enabled
            val response =
                if (enabled) {
                    mapOf("checkout_enabled" to "true", "size" to (if (second) "71" else "42"), "title" to "Pay now", "promo" to "true")
                } else {
                    mapOf("checkout_enabled" to "false", "compact" to "true")
                }
            active.value = activeValues(response)
            UpdateResult.Success
        }

    override suspend fun refresh(): UpdateResult {
        fetch()
        return activate()
    }
}

@Composable
public fun SampleApp(
    supplied: Featured? = null,
    configure: FeaturedBuilder.() -> Unit = {},
    onFrame: (Boolean, Int) -> Unit = { _, _ -> },
    changeLimit: (suspend (ConfigValues, Int?) -> Unit)? = null,
) {
    var owned by remember { mutableStateOf<Pair<Featured, Featured>?>(null) }
    var second by remember { mutableStateOf(false) }
    if (supplied == null) {
        LaunchedEffect(Unit) {
            suspend fun open(otherAccount: Boolean): Featured =
                Featured.create {
                    provider(DemoRemote(otherAccount))
                    configure()
                }
            open(false).use { first ->
                open(true).use { next ->
                    owned = first to next
                    try {
                        awaitCancellation()
                    } finally {
                        owned = null
                    }
                }
            }
        }
    }
    val session = supplied ?: (if (second) owned?.second else owned?.first) ?: return
    MaterialTheme(
        colorScheme =
            lightColorScheme(
                primary = Color(0xff126451),
                surface = Color(0xfff6f7f3),
                surfaceContainerHighest = Color(0xffdaeee5),
            ),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (supplied == null) {
                    Row(
                        Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (second) "Account · Sam" else "Account · Alex", style = MaterialTheme.typography.titleSmall)
                        TextButton({ second = !second }, Modifier.testTag("switch-account")) {
                            Text(if (second) "Switch to Alex" else "Switch to Sam")
                        }
                    }
                }
                key(session) { CheckoutDemo(session, onFrame, changeLimit) }
            }
        }
    }
}

@Composable
private fun CheckoutDemo(
    session: Featured,
    onFrame: (Boolean, Int) -> Unit,
    changeLimit: (suspend (ConfigValues, Int?) -> Unit)?,
) {
    val values = session.configValues
    val enabled by values.collectAsState(CheckoutFlags.newCheckout)
    val limit by values.collectAsState(CheckoutFlags.maxItems)
    SideEffect { onFrame(enabled, limit) }
    val compact by values.collectAsState(UiFlags.compactHeader)
    val promo by values.collectAsState(PromotionsFlags.promoBanner)
    val scope = rememberCoroutineScope()
    var status by remember(session) { mutableStateOf("Ready · no request sent") }
    var frozen by remember(session) { mutableStateOf<ConfigSnapshot?>(null) }

    fun update(
        label: String,
        action: suspend () -> UpdateResult,
    ) {
        scope.launch {
            status = label + " · " +
                when (val result = action()) {
                    UpdateResult.Success -> "success"
                    UpdateResult.NoChanges -> "no changes"
                    is UpdateResult.Failure -> result.cause.message.orEmpty()
                }
        }
    }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("FEATURED   /   2.0 ALPHA 01", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        if (!compact) Text("Checkout lab", style = MaterialTheme.typography.headlineLarge)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (enabled) "New checkout" else "Classic checkout",
                    Modifier.testTag(if (enabled) "new-checkout" else "classic-checkout"),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text("Limit: $limit", Modifier.testTag("limit"), style = MaterialTheme.typography.headlineMedium)
                Text("${values.inspect(CheckoutFlags.maxItems).source} · build default ${values.defaultValue(CheckoutFlags.maxItems)}")
                if (promo) Text("Free shipping")
            }
        }
        Text("Fetch stages the next response. Activate applies it. Refresh does both.")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ update("Fetch", session::fetch) }) { Text("Fetch") }
            OutlinedButton({ update("Activate", session::activate) }) { Text("Activate") }
        }
        Button({ update("Refresh", session::refresh) }, Modifier.fillMaxWidth().testTag("refresh")) { Text("Refresh") }
        Text(status, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton({ scope.launch { frozen = values.snapshot() } }) { Text("Freeze current limit") }
        frozen?.let { Text("Snapshot: ${it.getMaxItems()} · ${it.inspect(CheckoutFlags.maxItems).source}") }
        if (changeLimit != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ scope.launch { changeLimit(values, 6) } }) { Text("Set limit to 6") }
                OutlinedButton({ scope.launch { changeLimit(values, null) } }) { Text("Reset limit") }
            }
        }
    }
}
