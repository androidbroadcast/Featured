plugins {
    id("org.jetbrains.kotlin.jvm")
    id("dev.androidbroadcast.featured")
    application
}
kotlin { jvmToolchain(17) }
application { mainClass.set("qa.client.MainKt") }
dependencies {
    implementation(project(":shared"))
    testImplementation("dev.androidbroadcast.featured:featured-testing-junit4:2.0.0-alpha04-SNAPSHOT")
    testImplementation("dev.androidbroadcast.featured:featured-overrides:2.0.0-alpha04-SNAPSHOT")
}

featured {
    compilerPlugin { enabled = !providers.gradleProperty("withoutIr").isPresent }
    packageName = "qa.client"
    profiles {
        desktop("local", "dev")
        desktop("distribution", "prod")
    }
    flags("ClientFlags") { "local"(key = "client.local", default = true) }
}
