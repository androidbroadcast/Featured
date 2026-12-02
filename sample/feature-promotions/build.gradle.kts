import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    id("dev.androidbroadcast.featured")
}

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
        commonTest.dependencies {
            implementation(project(":featured-testing"))
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        commonMain.dependencies {
            api(project(":core"))
            api(libs.kotlinx.coroutines.core)
            // PromotionsFlagsViewModel is in this module's public API surface.
            api(libs.androidx.lifecycle.viewmodel)
        }
    }
}

featured {
    remoteFlags {
        boolean("promo_banner_enabled", default = false) {
            description = "Show the promotional banner on the main screen"
            category = "promotions"
        }
    }
}
