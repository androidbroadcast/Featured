package probe

import kotlinx.coroutines.runBlocking
import probe.bridge.selection

public fun render(enabled: Boolean): String = runBlocking { selection(enabled) }
