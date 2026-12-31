plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's class.javaloader
    id("dev.androidbroadcast.featured.internal.android-api-compat")
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.androidKmpLibrary) apply false
    alias(libs.plugins.composeHotReload) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.mavenPublish) apply false
    alias(libs.plugins.dokka)
}

tasks.register("publishToMavenCentral") {
    dependsOn(gradle.includedBuild("featured-gradle-plugin").task(":publishToMavenCentral"))
}

tasks.register("publishToMavenLocal") {
    dependsOn(gradle.includedBuild("featured-gradle-plugin").task(":publishToMavenLocal"))
}

spotless {
    val ktlintVersion = libs.versions.ktlint.get()
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**/*.kt")
        ktlint(ktlintVersion)
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**/*.kts")
        ktlint(ktlintVersion)
    }
}

// Robolectric uses SDK 34 for these tests and the newest SDK supported by the JDK for
// system resources. Resolve them separately so Gradle does not select just one version.
val runtimeSdk = configurations.detachedConfiguration(libs.robolectricSdk34.get()).apply { isTransitive = false }
val resourceSdk =
    configurations
        .detachedConfiguration(
            if (JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_21)) {
                libs.robolectricSdk36.get()
            } else {
                libs.robolectricSdk35.get()
            },
        ).apply { isTransitive = false }

val robolectricSdkDirectory = layout.buildDirectory.dir("robolectric")
val prepareRobolectricSdk by tasks.registering(Sync::class) {
    val verifiedSdkDir = providers.environmentVariable("FEATURED_ROBOLECTRIC_SDK_DIR").orNull
    if (verifiedSdkDir == null) {
        from(runtimeSdk, resourceSdk)
    } else {
        from(verifiedSdkDir)
    }
    into(robolectricSdkDirectory)
}

// The SDKs are test data shared by three modules. They must never be runtime dependencies.
configurations.consumable("robolectricSdkElements") {
    outgoing.artifact(robolectricSdkDirectory) { builtBy(prepareRobolectricSdk) }
}
