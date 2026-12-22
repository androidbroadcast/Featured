plugins {
    alias(libs.plugins.androidLibrary)
    // Keep AGP's built-in Kotlin on the compiler used by the shared tests.
    alias(libs.plugins.kotlinJvm) apply false
}

android {
    namespace = "dev.androidbroadcast.regression"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()
    defaultConfig {
        minSdk =
            libs.versions.alpha.minSdk
                .get()
                .toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Both variants compile the same test sources against published Android libraries.
    val version = providers.gradleProperty("featuredVersion").get()
    testImplementation("dev.androidbroadcast.featured:featured-firebase-provider:$version")
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.turbine)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
}
