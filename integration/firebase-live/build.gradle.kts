plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinJvm) apply false
}

android {
    namespace = "dev.androidbroadcast.featured.firebase.live"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()

    defaultConfig {
        applicationId = "dev.androidbroadcast.featured.firebase.live"
        minSdk =
            libs.versions.alpha.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Same application ID and signing key: an install -r retains the SDK's private state.
    flavorDimensions += "network"
    productFlavors {
        create("online") { dimension = "network" }
        create("offline") { dimension = "network" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val version = providers.gradleProperty("featuredVersion").get()
    implementation("dev.androidbroadcast.featured:featured-firebase-provider:$version")
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlin.testJunit)
    androidTestImplementation(libs.kotlinx.coroutines.playServices)
}
