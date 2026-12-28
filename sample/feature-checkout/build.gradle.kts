import dev.androidbroadcast.featured.gradle.FeaturedVisibility
import dev.androidbroadcast.featured.gradle.Resolver
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
}

apply(from = "../local-artifacts.gradle.kts")

kotlin {
    jvmToolchain(17)

    android {
        namespace = "dev.androidbroadcast.featured.sample.checkout"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
        }
    }
}

featured {
    packageName = "dev.androidbroadcast.featured.sample.checkout"
    visibility = FeaturedVisibility.PUBLIC
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = false) {
            requireConfig()
        }
        "maxItems"(key = "checkout.limit", default = 20) {
            remoteKey("size")
            defaultFor(target("jvm"), 40)
            defaultFor(target("android"), 30)
            defaultFor(target("iosArm64"), 25)
            defaultFor(target("iosSimulatorArm64"), 35)
        }
        "restricted"(key = "checkout.restricted", default = true) {
            requireConfig()
        }
        "timeout"(key = "checkout.timeout", default = 5000L) { remoteKey("timeout") }
        "factor"(key = "checkout.factor", default = 1.25) { remoteKey("factor") }
        "title"(key = "checkout.title", default = "Pay") {
            getter = "checkoutTitle"
            remoteKey("title")
        }
    }
    config {
        "checkout.enabled" {
            remote("checkout_enabled", Resolver.RemoteRequired)
            profile("release") { force(false) }
        }
        "checkout.restricted" {
            remote("restricted")
            profile("release") { force(false) }
        }
    }
}
