package probe

import kotlinx.coroutines.runBlocking

public fun render(enabled: Boolean): String = runBlocking { selection(enabled) }
