plugins {
    alias(libs.plugins.androidApplication)
    id("dev.androidbroadcast.featured.application")
    alias(libs.plugins.composeCompiler)
    id("checkout-lab.policies")
}

apply(from = "../local-artifacts.gradle.kts")

android {
    namespace = "dev.androidbroadcast.featured.sample.app"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()

    defaultConfig {
        applicationId = "dev.androidbroadcast.featured.sample"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = providers.gradleProperty("VERSION_NAME").get()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets.named("debug") {
        kotlin.directories.add("../debug/kotlin")
    }
    sourceSets.named("testDebug") {
        kotlin.directories.add("../debugTest/kotlin")
    }
    sourceSets.matching { it.name == "testRelease" }.configureEach {
        kotlin.directories.add("../releaseTest/kotlin")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
            )
        }
    }
}

dependencies {
    implementation(project(":sample:shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    debugImplementation(libs.compose.foundation)
    debugImplementation(libs.compose.material3)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.robolectric)
    androidTestImplementation(project(":featured-testing-junit4"))
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.androidx.espresso.core)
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

abstract class RobolectricSdkArguments : CommandLineArgumentProvider {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val directory: DirectoryProperty

    override fun asArguments(): Iterable<String> =
        listOf(
            "-Drobolectric.offline=true",
            "-Drobolectric.dependency.dir=${directory.get().asFile.absolutePath}",
        )
}

val sdkArguments = objects.newInstance<RobolectricSdkArguments>()
sdkArguments.directory.set(layout.buildDirectory.dir("robolectric"))
val prepareRobolectricSdk by tasks.registering(Sync::class) {
    from(runtimeSdk, resourceSdk)
    into(sdkArguments.directory)
}

tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricSdk)
    jvmArgumentProviders.add(sdkArguments)
}
