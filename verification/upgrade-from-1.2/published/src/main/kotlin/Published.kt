import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.generated.GeneratedLocalFlagsRoot
import dev.androidbroadcast.featured.generated.GeneratedRemoteFlagsRoot
import dev.androidbroadcast.featured.generated.isNewCheckoutEnabled
import dev.androidbroadcast.featured.javaprefs.JavaPreferencesConfigValueProvider
import java.util.prefs.Preferences

// Public bridges expose the original descriptors from this precompiled 1.2.0 consumer.
fun legacyLocalFlag(): ConfigParam<Boolean> = GeneratedLocalFlagsRoot.legacyLocal

fun legacyRemoteFlag(): ConfigParam<Boolean> = GeneratedRemoteFlagsRoot.legacyRemote

suspend fun main(args: Array<String>) {
    require(Regex("featured-upgrade-[A-Za-z0-9-]+").matches(args[0]))
    val node = Preferences.userRoot().node(args[0])
    val values = ConfigValues(localProvider = JavaPreferencesConfigValueProvider(node))
    val handwritten = ConfigParam("attempts", 1)
    val checkout = GeneratedLocalFlagsRoot.newCheckout
    when (args[1]) {
        "write" -> {
            values.override(legacyLocalFlag(), true)
            values.override(legacyRemoteFlag(), true)
            values.override(checkout, true)
            values.override(handwritten, 8)
            node.flush()
        }

        "restart" -> {
            check(!values.isNewCheckoutEnabled())
            values.initialize()
            values.warmUp(listOf(checkout, handwritten))
            check(values.isNewCheckoutEnabled())
            check(values.getValueCached(handwritten).value == 8)
        }

        else -> {
            error("Expected write or restart")
        }
    }
}
