@file:JvmName("DebugDesktop")

package dev.androidbroadcast.featured

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import java.io.File

fun main() {
    val path = File(System.getProperty("user.home"), ".featured/checkout-lab/overrides.flags")
    val installation = FeaturedOverrides(FileOverrideStorage(path.absolutePath))
    application {
        Window(onCloseRequest = ::exitApplication, title = "Featured · Checkout lab · Debug") {
            DebugSampleApp(installation)
        }
    }
}
