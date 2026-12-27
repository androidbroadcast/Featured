import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    id("dev.androidbroadcast.featured.application")
}

android {
    namespace = "probe.app"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()
    buildFeatures {
        compose = true
        buildConfig = true
    }
    defaultConfig {
        versionCode = 1
        versionName = "1"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
    }
    flavorDimensions += "product"
    productFlavors {
        create("alpha") { dimension = "product" }
        create("beta") { dimension = "product" }
        create("control") { dimension = "product" }
    }
    buildTypes.named("release") {
        isMinifyEnabled = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
}
val debugOnly = providers.gradleProperty("debugOnly").isPresent
androidComponents.beforeVariants { variant ->
    if (debugOnly && variant.buildType == "release") variant.enable = false
}

dependencies {
    implementation("dev.androidbroadcast.featured.fixture:feature:1.0")
    implementation(project(":bridge"))
    implementation("dev.androidbroadcast.featured:featured-core:${providers.gradleProperty("VERSION_NAME").get()}")
    implementation(libs.compose.runtime)
    testImplementation(libs.junit)
}

val readOnly = providers.gradleProperty("readOnlyPanel").isPresent
featured {
    packageName = "probe.app"
    flags("LocalFlags") {
        "entry"(key = "app.entry", default = false) { category(FlagCategory.Experimental) }
    }
    compilerPlugin { enabled = providers.gradleProperty("ir").isPresent }
    policies {
        val qa =
            profile("qa") {
                policy(FlagCategory.Experimental) { dynamic() }
                policy(FlagCategory.Rollout) { dynamic() }
                if (!readOnly) overrides()
                inspector()
            }
        val locked =
            profile("locked") {
                policy(FlagCategory.Experimental) { force(true) }
                policy(FlagCategory.Rollout) { dynamic() }
                overrides()
                inspector()
            }
        for (product in listOf("alpha", "beta", "control")) {
            val production =
                profile(product) {
                    policy(FlagCategory.Experimental) { force(product == "beta") }
                    policy(FlagCategory.Rollout) { dynamic() }
                }
            android("${product}Debug", if (product == "beta") locked else qa)
            android("${product}Release", production)
        }
    }
}
