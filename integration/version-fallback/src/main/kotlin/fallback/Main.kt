package fallback

import dev.androidbroadcast.featured.Featured

suspend fun main() {
    val app = Featured.create()
    check(app.configValues.isReadyEnabled())
    app.close()
    println("Fallback OK")
}
