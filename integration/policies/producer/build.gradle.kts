import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
    `maven-publish`
}

group = "dev.androidbroadcast.featured.fixture"
version = "1.0"
val featuredVersion = providers.gradleProperty("VERSION_NAME").get()
kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "probe.feature"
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
        implementation("dev.androidbroadcast.featured:featured-core:$featuredVersion")
        api(libs.kotlinx.coroutines.core)
    }
}

featured {
    packageName = "probe"
    compilerPlugin { enabled = providers.gradleProperty("ir").isPresent }
    flags("CheckoutFlags") {
        "express"(key = "checkout.express", default = false) {
            category(FlagCategory.Experimental)
            remoteKey("express")
        }
        "gift"(key = "checkout.gift", default = false) {
            category(FlagCategory.Rollout)
            remoteKey("gift")
        }
        "limit"(key = "checkout.limit", default = 12)
    }
}
