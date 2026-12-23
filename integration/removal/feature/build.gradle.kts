plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
}

val apple = providers.gradleProperty("apple").isPresent
val decision = providers.gradleProperty("decision").get()
val useIr = providers.gradleProperty("ir").isPresent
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
    if (apple) {
        iosArm64()
        iosSimulatorArm64()
    }
    sourceSets.commonMain.dependencies {
        implementation("dev.androidbroadcast.featured:featured-core:$featuredVersion")
        api(libs.kotlinx.coroutines.core)
    }
}

featured {
    packageName = "probe"
    compilerPlugin { enabled = useIr }
    flags("CheckoutFlags") {
        "express"(key = "checkout.express", default = false) {
            remoteKey("express")
            if (decision != "dynamic") {
                val fixed = decision.toBooleanStrict()
                forceFor(target("jvm"), fixed)
                forceFor(target("android"), fixed)
                if (apple) {
                    forceFor(target("iosArm64"), fixed)
                    forceFor(target("iosSimulatorArm64"), fixed)
                }
            }
        }
        "gift"(key = "checkout.gift", default = false) { remoteKey("gift") }
    }
}
