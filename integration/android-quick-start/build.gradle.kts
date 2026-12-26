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
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha02")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha02")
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
        "restricted"(key = "checkout.restricted", default = true) {
            forceFor("release", false)
        }
    }
    overrides { enableFor("debug") }
}
