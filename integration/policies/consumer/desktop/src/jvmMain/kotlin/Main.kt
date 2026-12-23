package probe.desktop

import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.runBlocking

internal fun localFlag(): Boolean = runBlocking { Featured.create().use { it.configValues.isFastEnabled() } }

public fun main(args: Array<String>) {
    val value = localFlag()
    check(value == args.isEmpty()) { "Unexpected policy for ${args.toList()}: $value" }
    if (args.isNotEmpty()) {
        val loader = Featured::class.java.classLoader
        check(loader.getResource("probe/CheckoutFlags.class") == null)
        check(loader.getResource("probe/bridge/BridgeFlags.class") == null)
        check(loader.getResource("dev/androidbroadcast/featured/inspector/GeneratedInspectorGroups.class") == null)
    }
    println("Desktop policy = $value")
}
