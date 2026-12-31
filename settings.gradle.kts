rootProject.name = "Featured"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("featured-gradle-plugin")
    includeBuild("sample/build-logic")
    includeBuild("gradle/android-api-compat")

    @Suppress("UnstableApiUsage")
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {

    @Suppress("UnstableApiUsage")
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        // CI stages the original POM and JAR for this large test dependency.
        providers.environmentVariable("FEATURED_ROBOLECTRIC_NATIVE_REPO").orNull?.let { directory ->
            exclusiveContent {
                forRepository {
                    maven {
                        name = "VerifiedRobolectricNative"
                        url = file(directory).toURI()
                    }
                }
                filter { includeModule("org.robolectric", "nativeruntime-dist-compat") }
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(":sample:shared")
include(":sample:feature-checkout")
include(":sample:feature-promotions")
include(":sample:feature-ui")
include(":sample:android-app")
include(":sample:ios-app")
include(":sample:desktop")
include(":core")
include(":legacy-core")
include(":featured-compose")
include(":featured-compiler-plugin")
include(":featured-debug-ui")
include(":featured-inspector")
include(":featured-testing")
include(":featured-testing-junit4")
include(":featured-overrides")

include(":featured-platform")
include(":featured-bom")
include(":featured-detekt-rules")
include(":featured-lint-rules")
include(":featured-shrinker-tests")
include(":featured-swift-dce-tests")

include(":providers:appmetrica")
include(":providers:configcat")
include(":providers:datastore")
include(":providers:firebase")
include(":providers:javaprefs")
include(":providers:nsuserdefaults")
include(":providers:sharedpreferences")
