plugins {
    id("org.jetbrains.kotlin.jvm")
    id("dev.androidbroadcast.featured") version "2.0.0-alpha01"
    application
}
kotlin { jvmToolchain(17) }
application { mainClass.set("fallback.MainKt") }
dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
}
featured {
    packageName = "fallback"
    flags("FallbackFlags") { "ready"(key = "compat.ready", default = true) }
}
