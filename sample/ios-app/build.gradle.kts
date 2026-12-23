import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.skie)
    id("dev.androidbroadcast.featured.application")
    id("checkout-lab.policies")
}

apply(from = "../local-artifacts.gradle.kts")

skie { analytics { enabled.set(false) } }

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "FeaturedSampleApp"
            isStatic = true
            binaryOption("bundleId", "dev.androidbroadcast.featured.sample.framework")
            export(project(":core"))
            export(project(":sample:feature-checkout"))
            export(project(":sample:feature-promotions"))
            export(project(":sample:feature-ui"))
        }
    }
    sourceSets.commonMain.dependencies {
        implementation(project(":sample:shared"))
        implementation(libs.compose.runtime)
        implementation(libs.compose.ui.core)
        api(project(":core"))
        api(project(":sample:feature-checkout"))
        api(project(":sample:feature-promotions"))
        api(project(":sample:feature-ui"))
    }
}

kotlin.targets.withType<KotlinNativeTarget>().configureEach {
    binaries.withType<Framework>().matching { it.buildType == NativeBuildType.DEBUG }.configureEach {
        compilation.defaultSourceSet.kotlin.srcDir("../debug/kotlin")
        compilation.defaultSourceSet.dependencies {
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
        }
    }
}
