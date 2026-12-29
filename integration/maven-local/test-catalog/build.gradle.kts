plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("dev.androidbroadcast.featured")
}
kotlin {
    jvmToolchain(17)
    jvm()
    iosArm64()
    iosSimulatorArm64()
    sourceSets.commonMain.dependencies {
        implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT")
    }
}
featured {
    config {
        for (key in listOf("binary.experiment", "shared.experiment")) {
            key {
                force(false)
                profile("development") { local(default = true) }
                profile("locked") { force(true) }
            }
        }
    }
}
