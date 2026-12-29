import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android") apply false
    id("dev.androidbroadcast.featured.application")
}

android {
    namespace = "example.checkout"
    compileSdk = 36
    defaultConfig {
        minSdk = 23
        targetSdk = 36
        versionCode = 1
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

val restrictedRelease =
    when (providers.gradleProperty("restricted").orNull) {
        null, "false" -> false
        "true" -> true
        else -> error("restricted must be true or false (-Prestricted=true|false)")
    }

dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha04-SNAPSHOT")
    testImplementation("junit:junit:4.13.2")
}

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = false) {
            remoteKey("checkout_enabled")
            resolver(Resolver.RemoteRequired)
        }
        "maxItems"(key = "checkout.limit", default = 20) {
            remoteKey("size")
            defaultFor("debug", 40)
        }
        "restricted"(key = "checkout.restricted", default = false) {
            defaultFor("debug", true)
            forceFor("release", restrictedRelease)
        }
    }
    compilerPlugin { enabled = !providers.gradleProperty("withoutIr").isPresent }
    overrides { enableFor("debug") }
}
