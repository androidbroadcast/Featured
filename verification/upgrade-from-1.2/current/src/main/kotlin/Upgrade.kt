import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.generated.GeneratedLocalFlagsRoot
import dev.androidbroadcast.featured.generated.GeneratedRemoteFlagsRoot
import dev.androidbroadcast.featured.javaprefs.JavaPreferencesConfigValueProvider
import java.util.prefs.Preferences

// This application owns these two legacy keys. Prefer an existing scoped value on retry.
private fun Preferences.moveOverride(
    legacy: String,
    destination: String,
) {
    val value = get(legacy, null) ?: return
    if (get(destination, null) == null) put(destination, value)
    flush()
    remove(legacy)
    flush()
}

suspend fun main(args: Array<String>) {
    val nodeName = args.single()
    require(Regex("featured-upgrade-[A-Za-z0-9-]+").matches(nodeName))
    val node = Preferences.userRoot().node(nodeName)
    val handwritten = ConfigParam("attempts", 1)
    val local = GeneratedLocalFlagsRoot.newCheckout
    val remote = GeneratedRemoteFlagsRoot.newCheckout

    suspend fun open() =
        ConfigValues(localProvider = JavaPreferencesConfigValueProvider(node)).also {
            it.initialize()
            it.warmUp(listOf(handwritten, local, remote))
        }

    fun migrate() {
        node.moveOverride("attempts", "ANY:attempts")
        node.moveOverride("new_checkout", "LOCAL:new_checkout")
    }

    try {
        check(node.getBoolean("new_checkout", false) && node.getInt("attempts", 0) == 8)
        val before = open()
        check(before.getValueCached(local) == ConfigValue(false, ConfigValue.Source.DEFAULT))
        check(before.getValueCached(handwritten) == ConfigValue(1, ConfigValue.Source.DEFAULT))
        migrate()
        val after = open()
        check(after.getValueCached(local) == ConfigValue(true, ConfigValue.Source.LOCAL))
        check(after.getValueCached(handwritten) == ConfigValue(8, ConfigValue.Source.LOCAL))
        check(after.getValueCached(remote) == ConfigValue(false, ConfigValue.Source.DEFAULT))
        after.resetOverride(local)
        after.override(handwritten, 9)
        migrate()
        val restarted = open()
        check(restarted.getValueCached(local) == ConfigValue(false, ConfigValue.Source.DEFAULT))
        check(restarted.getValueCached(handwritten) == ConfigValue(9, ConfigValue.Source.LOCAL))
        check(restarted.getValueCached(remote) == ConfigValue(false, ConfigValue.Source.DEFAULT))
    } finally {
        node.removeNode()
        Preferences.userRoot().flush()
    }
}
