plugins {
    id("org.jetbrains.kotlin.jvm")
    id("dev.androidbroadcast.featured")
}

kotlin { jvmToolchain(17) }
dependencies { implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT") }

featured {
    packageName = "qa.hidden"
    flags("LibraryFlags") { "discount"(key = "hidden.discount", default = 5) }
}
