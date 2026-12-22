import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)
    jvm()

    sourceSets {
        jvmTest.dependencies {
            implementation(libs.kotlin.testJunit)
            implementation(libs.desktop.ui.test)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
            implementation(project(":sample:shared"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.androidbroadcast.featured.MainDesktop"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "dev.androidbroadcast.featured"
            // Native installers require a numeric version.
            packageVersion = "2.0.0"
        }
    }
}
