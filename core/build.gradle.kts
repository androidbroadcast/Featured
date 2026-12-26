import co.touchlab.skie.configuration.DefaultArgumentInterop
import co.touchlab.skie.configuration.EnumInterop
import co.touchlab.skie.configuration.FlowInterop
import co.touchlab.skie.configuration.SealedInterop
import co.touchlab.skie.configuration.SuspendInterop
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    id("dev.androidbroadcast.featured.internal.android-api-compat")
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.skie)
    alias(libs.plugins.kover)
    alias(libs.plugins.mavenPublish)
    alias(libs.plugins.dokka)
}

kotlin {
    explicitApi()
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
    }

    android {
        namespace = "dev.androidbroadcast.featured.core"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        aarMetadata {
            minCompileSdk =
                libs.versions.alpha.minCompileSdk
                    .get()
                    .toInt()
        }
        minSdk =
            libs.versions.alpha.minSdk
                .get()
                .toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    val xcf = XCFramework("FeaturedCore")
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "FeaturedCore"
            isStatic = true
            xcf.add(this)
        }
    }

    jvm()

    sourceSets {
        commonMain.dependencies {
            api(libs.alpha.stdlib)
            api(libs.kotlinx.coroutines.core)
        }

        @Suppress("unused")
        val commonTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.turbine)
            }
        }
    }
}

configurations.named("lintPublish") {
    // kotlin-stdlib is provided by the lint host at runtime; exclude it so AGP
    // sees exactly one JAR in lintPublish and does not fail with "Found more than one jar".
    isTransitive = false
}

dependencies {
    lintPublish(project(":featured-lint-rules"))
}

// Zips the release XCFramework for distribution via Swift Package Manager.
// Output: build/xcframeworks/FeaturedCore.xcframework.zip
val zipXCFramework by tasks.registering(Zip::class) {
    description = "Zips the release FeaturedCore XCFramework for SPM distribution"
    group = "build"

    dependsOn("assembleFeaturedCoreReleaseXCFramework")

    from(layout.buildDirectory.dir("XCFrameworks/release"))
    include("FeaturedCore.xcframework/**")
    archiveFileName.set("FeaturedCore.xcframework.zip")
    destinationDirectory.set(layout.buildDirectory.dir("xcframeworks"))
}

skie {
    features {
        coroutinesInterop.set(true)
        group {
            SuspendInterop.Enabled(true)
            FlowInterop.Enabled(true)
            DefaultArgumentInterop.Enabled(true)
            EnumInterop.Enabled(true)
            SealedInterop.Enabled(true) // or false
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    coordinates(
        groupId = "dev.androidbroadcast.featured",
        artifactId = "featured-core",
    )
    pom {
        name.set("Featured Core")
        description.set("Core module for Featured – type-safe, reactive KMP configuration management")
        inceptionYear.set("2024")
        url.set("https://github.com/AndroidBroadcast/Featured")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("androidbroadcast")
                name.set("Kirill Rozov")
                url.set("https://github.com/androidbroadcast")
            }
        }
        scm {
            url.set("https://github.com/AndroidBroadcast/Featured")
            connection.set("scm:git:git://github.com/AndroidBroadcast/Featured.git")
            developerConnection.set("scm:git:ssh://git@github.com/AndroidBroadcast/Featured.git")
        }
    }
}

kover {
    reports {
        filters {
            excludes {
                classes("*Test*", "*Mock*", "*Fake*")
                // Platform-specific logging actuals are not executable from JVM tests;
                // logging is not business logic and does not need coverage measurement.
                classes("dev.androidbroadcast.featured.LogProviderError*")
            }
        }

        total {
            html {
                onCheck = false
            }

            xml {
                onCheck = false
            }

            log {
                onCheck = true
                header = "Code coverage summary for :core module"
                format = "Line coverage: <value>%"
            }

            verify {
                onCheck = true

                rule {
                    minBound(90)
                }
            }
        }
    }
}
