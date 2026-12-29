import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("dev.androidbroadcast.featured.application")
}
android {
    namespace = "qa.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "qa.featured.consumer"
        minSdk = 23
        targetSdk = 36
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    flavorDimensions += "environment"
    productFlavors {
        create("qa") { dimension = "environment" }
        create("prod") { dimension = "environment" }
    }
    buildTypes {
        create("staging") {
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":shared"))
    implementation(project(":library"))
    implementation(project(":bridge"))
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha04-SNAPSHOT"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-compose")
    implementation("dev.androidbroadcast.featured:featured-firebase-provider")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.11.0")
    testImplementation("dev.androidbroadcast.featured:featured-testing")
    testImplementation("dev.androidbroadcast.featured:featured-testing-junit4")
    add("testQaImplementation", "androidx.test.ext:junit:1.3.0")
    add("testQaImplementation", "org.robolectric:robolectric:4.16.1")
}
featured {
    packageName = "qa.app"
    inspector { enableFor("qaDebug") }
    compilerPlugin { enabled = !providers.gradleProperty("withoutIr").isPresent }
    flags("AppFlags") {
        "checkout"(key = "app.checkout", default = true) {
            remoteKey("on")
            resolver(Resolver.RemoteRequired)
            resolverFor("qaDebug", Resolver.DefaultOnly)
        }
        "maxItems"(key = "app.limit", default = 20) {
            remoteKey("size")
            defaultFor("qaDebug", 40)
            defaultFor("prodDebug", 30)
            defaultFor("qaRelease", 22)
            defaultFor("prodRelease", 21)
            defaultFor("qaStaging", 80)
        }
        "durationMs"(key = "app.duration", default = 9000000000L)
        "ratio"(key = "app.ratio", default = 1.25)
        "heading"(key = "app.heading", default = "Pay") { getter = "readHeading" }
    }
}
