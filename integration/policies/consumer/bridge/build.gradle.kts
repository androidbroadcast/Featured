import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
}

val featuredVersion = providers.gradleProperty("VERSION_NAME").get()
kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "probe.bridge"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
    }
    if (providers.gradleProperty("apple").isPresent) {
        iosArm64()
        iosSimulatorArm64()
    }
    sourceSets.commonTest.dependencies { implementation(kotlin("test")) }
    sourceSets.commonMain.dependencies {
        implementation("dev.androidbroadcast.featured.fixture:feature:1.0")
        implementation("dev.androidbroadcast.featured:featured-core:$featuredVersion")
        api(libs.kotlinx.coroutines.core)
    }
}

featured {
    packageName = "probe.bridge"
    compilerPlugin { enabled = providers.gradleProperty("ir").isPresent }
    flags("BridgeFlags") {
        "bridge"(key = "bridge.enabled", default = true) { category(FlagCategory.Rollout) }
    }
}
