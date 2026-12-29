package qa.client

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import qa.shared.getTargetNumber
import qa.shared.isExperimentEnabled
import qa.shared.isLockedEnabled

fun fixed(reader: () -> ConfigReader): Boolean = reader().isLockedEnabled()

suspend fun main() {
    val app = Featured.create()
    val values = app.configValues
    var calls = 0
    check(
        fixed {
            calls++
            values
        },
    )
    check(calls == 1)
    check(values.isLocalEnabled())
    check(!values.isExperimentEnabled())
    check(values.getTargetNumber() == 2)
    println("JVM consumer: target=2, fixed=true, calls=$calls")
    app.close()
}
