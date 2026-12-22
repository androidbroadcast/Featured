package qa.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.compose.collectAsState
import dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import qa.binary.getDelay
import qa.binary.getLow
import qa.binary.getMessage
import qa.binary.getRate
import qa.binary.isBannerEnabled
import qa.library.getCount
import qa.library.isEntryEnabled
import qa.library.isSafeEnabled
import qa.shared.getTargetNumber

fun firebaseAdapter(sdk: FirebaseRemoteConfig) = FirebaseConfigValueProvider(sdk)

fun binaryProbe(reader: ConfigReader): Boolean = reader.isBannerEnabled()

fun fixedTypes(reader: ConfigReader): List<Any> =
    listOf(reader.getLow(), reader.getDelay(), reader.getRate(), reader.getMessage())

fun libraryProbe(reader: () -> ConfigReader): Boolean = reader().isEntryEnabled()

fun policyProbe(reader: ConfigReader): Boolean = reader.isSafeEnabled()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val app = Featured.create()
            try {
                val values = app.configValues
                check(binaryProbe(values))
                check(values.getTargetNumber() == 1)
                setContent {
                    val count = values.collectAsState(AppFlags.maxItems).value
                    val group = values.collectAsState(AppFlags).value
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        BasicText("${BuildConfig.FLAVOR} ${BuildConfig.BUILD_TYPE} · $count / ${values.getCount()} · ${group?.heading}")
                    }
                }
                awaitCancellation()
            } finally {
                app.close()
            }
        }
    }
}
