plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
}

val count = providers.gradleProperty("flags").get().toInt()
val versionUnderTest = providers.gradleProperty("featuredVersion").get()

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "bench.model"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.alpha.minSdk
                .get()
                .toInt()
    }
    sourceSets {
        commonMain.dependencies {
            implementation("dev.androidbroadcast.featured:featured-core:$versionUnderTest")
            // This entire standalone consumer is a QA workload.
            implementation("dev.androidbroadcast.featured:featured-overrides:$versionUnderTest")
        }
    }
}

featured {
    packageName = "bench"
    flags("Flags") {
        "number"(key = "k0", default = 0) { remoteKey("k0") }
        "local"(key = "k1", default = 1001)
        "missing"(key = "k2", default = -1) { remoteKey("absent") }
        "toggle"(key = "k3", default = false) { remoteKey("k3") }
        "title"(key = "k4", default = "") { remoteKey("k4") }
        "delayMs"(key = "k5", default = 0L) { remoteKey("k5") }
        "ratio"(key = "k6", default = 0.0) { remoteKey("k6") }
        "invalid"(key = "k7", default = -2) { remoteKey("k7") }
        "locked"(key = "k8", default = true) {
            remoteKey("k8")
            forceFor(target("jvm"), false)
            forceFor(target("android"), false)
        }
        for (i in 9 until count) {
            "item$i"(key = "k$i", default = 0) { remoteKey("k$i") }
        }
    }
}

tasks.register<Sync>("installJvm") {
    into(layout.buildDirectory.dir("runtime"))
    from(tasks.named("jvmJar"), configurations.named("jvmRuntimeClasspath"))
}
