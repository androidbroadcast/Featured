import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    id("dev.androidbroadcast.featured.application")
    id("checkout-lab.policies")
}

apply(from = "../local-artifacts.gradle.kts")

kotlin {
    jvmToolchain(17)
    jvm {
        compilations.getByName("test").associateWith(compilations.getByName("debug"))
        val main = compilations.getByName("main")
        val distributionTest =
            compilations.create("distributionTest") {
                associateWith(main)
                defaultSourceSet.kotlin.srcDir("../releaseTest/kotlin")
                defaultSourceSet.dependencies {
                    implementation(libs.kotlin.testJunit)
                    implementation(libs.desktop.ui.test)
                }
            }
        tasks.register<Test>("testDistribution") {
            group = "verification"
            description = "Exercise the desktop distribution policy before shrinking."
            testClassesDirs = distributionTest.output.classesDirs
            // Only the application JAR contains the distribution policy. No debug output is on this path.
            classpath = files(tasks.named("jvmJar"), distributionTest.output.allOutputs, distributionTest.runtimeDependencyFiles)
        }
    }

    sourceSets {
        jvmTest { kotlin.srcDir("../debugTest/kotlin") }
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

kotlin.sourceSets.named("jvmDebug") {
    kotlin.srcDir("../debug/kotlin")
    dependencies {
        implementation(libs.compose.foundation)
        implementation(libs.compose.material3)
    }
}

val debugLauncher =
    tasks.named<JavaExec>("runFeaturedDebug") {
        mainClass.set("dev.androidbroadcast.featured.DebugDesktop")
    }

tasks.named<Test>("jvmTest") {
    classpath = files(debugLauncher.get().classpath, classpath)
}

// Compose registers its launch tasks after evaluation. Its release tasks keep the distribution JAR.
afterEvaluate {
    tasks.named<JavaExec>("run") {
        mainClass.set(debugLauncher.get().mainClass)
        classpath = debugLauncher.get().classpath
    }
}

compose.desktop {
    application {
        mainClass = "dev.androidbroadcast.featured.MainDesktop"

        buildTypes.release.proguard {
            version.set(libs.versions.proguard)
            optimize.set(true)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "dev.androidbroadcast.featured"
            // Native installers require a numeric version.
            packageVersion = "2.0.0"
        }
    }
}
