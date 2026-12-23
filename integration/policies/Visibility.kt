package probe

import dev.androidbroadcast.featured.ConfigReader
import probe.bridge.BridgeFlags
import probe.bridge.isBridgeEnabled
import probe.bridge.privateUtility

// Negative compilation fixture. An inspector must not make its dependencies friends of user code.
internal fun illegalRead(reader: ConfigReader): Boolean {
    println(BridgeFlags.bridge)
    return reader.isBridgeEnabled() && privateUtility()
}
