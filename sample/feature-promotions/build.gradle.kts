import dev.androidbroadcast.featured.gradle.FeaturedVisibility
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
        namespace = "dev.androidbroadcast.featured.sample.promotions"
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
    packageName = "dev.androidbroadcast.featured.sample.promotions"
    visibility = FeaturedVisibility.PUBLIC
    flags("PromotionsFlags") {
        "promoBanner"(key = "promo.banner", default = false) {
            description("Free shipping banner")
            requireConfig()
        }
    }
    config {
        "promo.banner" {
            remote("promo")
        }
    }
}
