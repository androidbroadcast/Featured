package probe.desktop

import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.runBlocking

internal fun localFlag(): Boolean = runBlocking { Featured.create().use { it.configValues.isFastEnabled() } }

public fun main(args: Array<String>) {
    val value = localFlag()
    check(value == args.isEmpty()) { "Unexpected policy for ${args.toList()}: $value" }
    println("Desktop policy = $value")
}
