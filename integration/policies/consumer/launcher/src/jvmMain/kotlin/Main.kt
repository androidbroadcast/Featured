package probe

import kotlinx.coroutines.runBlocking
import probe.bridge.selection

fun main(args: Array<String>) {
    println(runBlocking { selection(args.single().toBooleanStrict()) })
}
