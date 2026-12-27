plugins {
    id("org.jetbrains.kotlin.jvm")
    id("dev.androidbroadcast.featured")
    application
}
kotlin { jvmToolchain(17) }
application { mainClass.set("qa.client.MainKt") }
dependencies {
    implementation(project(":shared"))
    testImplementation("dev.androidbroadcast.featured:featured-testing-junit4:2.0.0-alpha02")
    testImplementation("dev.androidbroadcast.featured:featured-overrides:2.0.0-alpha02")
}

featured {
    compilerPlugin { enabled = !providers.gradleProperty("withoutIr").isPresent }
    packageName = "qa.client"
    flags("ClientFlags") { "local"(key = "client.local", default = true) }
}
