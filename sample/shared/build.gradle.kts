import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    id("dev.androidbroadcast.featured")
}

apply(from = "../local-artifacts.gradle.kts")

kotlin {
    jvmToolchain(17)

    android {
        namespace = "dev.androidbroadcast.featured.sample"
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
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)
            implementation(project(":featured-compose"))
            api(project(":core"))
            api(project(":sample:feature-checkout"))
            api(project(":sample:feature-promotions"))
            api(project(":sample:feature-ui"))
        }
        commonTest.dependencies {
            implementation(project(":featured-overrides"))
            implementation(libs.turbine)
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

featured {
    compilerPlugin { enabled = !providers.gradleProperty("skipFeaturedIr").isPresent }
}
