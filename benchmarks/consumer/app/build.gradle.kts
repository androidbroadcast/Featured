import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    alias(libs.plugins.androidApplication)
    id("dev.androidbroadcast.featured.application")
}

android {
    namespace = "bench.app"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()
    defaultConfig {
        applicationId = "bench.app.buildprobe"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}
androidComponents {
    beforeVariants(selector().withBuildType("debug")) { it.enable = false }
}

dependencies {
    repeat(49) { implementation(project(":feature$it")) }
    implementation("androidx.activity:activity:${libs.versions.androidx.activity.get()}")
    implementation(libs.kotlinx.coroutines.android)
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
}

featured {
    packageName = "bench.app"
    compilerPlugin { enabled = providers.gradleProperty("useIr").get().toBoolean() }
    flags("AppFlags") {
        "guarded"(key = "gate.off", default = true) {
            remoteKey("live")
            forceFor("release", false)
        }
        "always"(key = "gate.on", default = false) {
            remoteKey("live")
            forceFor("release", true)
        }
        "dynamic"(key = "gate.dynamic", default = false) { remoteKey("live") }
        "fallback"(key = "gate.fallback", default = false) {
            remoteKey("live")
            resolver(Resolver.DefaultOnly)
        }
    }
}
