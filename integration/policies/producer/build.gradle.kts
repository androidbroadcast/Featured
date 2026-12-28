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
        "express"(key = "checkout.express", default = false)
        "gift"(key = "checkout.gift", default = false) { requireConfig() }
        "limit"(key = "checkout.limit", default = 12)
    }
    config {
        "checkout.gift" { remote("gift") }
    }
}
