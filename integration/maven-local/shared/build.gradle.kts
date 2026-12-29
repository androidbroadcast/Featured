import dev.androidbroadcast.featured.gradle.FeaturedVisibility

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("dev.androidbroadcast.featured")
}
kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "qa.shared"
        compileSdk = 37
        minSdk = 23
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies {
            api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT")
        }
        commonTest.dependencies {
            implementation(project(":test-catalog"))
            implementation(kotlin("test"))
            implementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha04-SNAPSHOT")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
        }
    }
}
featured {
    testProfile("development")
    packageName = "qa.shared"
    visibility = FeaturedVisibility.PUBLIC
    flags("SharedFlags") {
        "experiment"(key = "shared.experiment", default = false)
        "targetNumber"(key = "shared.target", default = 0) {
            defaultFor(target("android"), 1)
            defaultFor(target("jvm"), 2)
            defaultFor(target("iosArm64"), 3)
            defaultFor(target("iosSimulatorArm64"), 4)
        }
        "locked"(key = "shared.locked", default = false) { forceFor(target("jvm"), true) }
    }
}
