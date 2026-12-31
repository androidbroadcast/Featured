import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    `java-library`
    alias(libs.plugins.kotlinJvm)
    id("dev.androidbroadcast.featured")
}

kotlin { jvmToolchain(17) }

dependencies {
    api("dev.androidbroadcast.featured:featured-core:${providers.gradleProperty("VERSION_NAME").get()}")
}

featured {
    packageName = "probe.rollout"
    compilerPlugin { enabled = providers.gradleProperty("ir").isPresent }
    flags("RolloutFlags") {
        "supported"(key = "rollout.build", default = false) { requireConfig() }
        // Deliberately positive. RemoteRequired still rejects a missing candidate.
        "confirmed"(key = "rollout.confirmation", default = true) {
            remoteKey("rollout")
            resolver(Resolver.RemoteRequired)
        }
        "combined"(key = "rollout.combined", default = false) { requireConfig() }
    }
}
