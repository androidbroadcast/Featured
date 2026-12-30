package probe.app

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.widget.TextView
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import probe.canUseExpressCheckout
import probe.selection

internal suspend fun deliveryLabel(enabled: Boolean): String {
    val remote =
        object : RemoteConfig {
            override val active = MutableStateFlow(activeValues(mapOf("express" to enabled.toString())))

            override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
        }
    return Featured.create { provider(remote) }.use { session ->
        val live = session.configValues
        check(live.canUseExpressCheckout() == live.snapshot().canUseExpressCheckout())
        if (live.canUseExpressCheckout()) "FT_PRIORITY_8410" else "FT_ECONOMY_3512"
    }
}

// This Android API call gives the DEX check an observable instruction in addition to the string.
private fun heapDiagnostic(): String = "FT_DIAGNOSTIC_2194 " + Debug.getRuntimeStat("art.gc.gc-count")

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val enabled = intent.getBooleanExtra("enabled", false)
        val server = enabled.takeIf { intent.hasExtra("enabled") }
        val description =
            runBlocking {
                val route = selection(enabled) + "/" + deliveryLabel(enabled) + "/" + rolloutLabel(server)
                Featured.create().use { session ->
                    if (session.configValues.isEntryEnabled()) route + "/" + heapDiagnostic() else route
                }
            }
        setContentView(TextView(this).apply { text = description })
    }
}
