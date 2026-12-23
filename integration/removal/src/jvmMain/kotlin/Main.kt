package probe

import kotlinx.coroutines.runBlocking

fun main(args: Array<String>) {
    println(runBlocking { selection(args.single().toBooleanStrict()) })
}
