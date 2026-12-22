plugins {
    id("dev.androidbroadcast.featured.internal.android-api-compat")
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.kover)
    alias(libs.plugins.mavenPublish)
    alias(libs.plugins.dokka)
}

android {
    namespace = "dev.androidbroadcast.featured.firebase"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        aarMetadata {
            minCompileSdk =
                libs.versions.alpha.minCompileSdk
                    .get()
                    .toInt()
        }
        minSdk =
            libs.versions.alpha.minSdk
                .get()
                .toInt()
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

val fixtureDirectory = layout.projectDirectory.dir("../../docs/specs/2.0-alpha01/fixtures")
androidComponents.onVariants { variant ->
    variant.androidTest
        ?.sources
        ?.assets
        ?.addStaticSourceDirectory(fixtureDirectory.asFile.absolutePath)
}
tasks.withType<Test>().configureEach {
    inputs.dir(fixtureDirectory)
    systemProperty("featured.fixtures", fixtureDirectory.asFile.absolutePath)
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    coordinates(
        groupId = "dev.androidbroadcast.featured",
        artifactId = "featured-firebase-provider",
    )
    pom {
        name.set("Featured Firebase Provider")
        description.set("Firebase Remote Config provider for Featured – remote flag values via Firebase")
        inceptionYear.set("2024")
        url.set("https://github.com/AndroidBroadcast/Featured")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("androidbroadcast")
                name.set("Kirill Rozov")
                url.set("https://github.com/androidbroadcast")
            }
        }
        scm {
            url.set("https://github.com/AndroidBroadcast/Featured")
            connection.set("scm:git:git://github.com/AndroidBroadcast/Featured.git")
            developerConnection.set("scm:git:ssh://git@github.com/AndroidBroadcast/Featured.git")
        }
    }
}

dependencies {
    api(libs.alpha.stdlib)
    api(project(":core"))

    api(platform(libs.firebase.bom))
    api(libs.firebase.config)
    testImplementation(libs.kotlinx.serialization.json)

    implementation(libs.kotlinx.coroutines.playServices)

    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlin.testJunit)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("Test")) {
        compilerOptions {
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
            freeCompilerArgs.add("-Xexplicit-api=strict")
        }
    }
}

kover {
    reports {
        filters {
            excludes {
                classes("*Test*", "*Mock*", "*Fake*")
            }
        }

        total {
            html {
                onCheck = false
            }

            xml {
                onCheck = false
            }

            log {
                onCheck = true
                header = "Code coverage summary for :firebase-provider module"
                format = "Line coverage: <value>%"
            }

            verify {
                onCheck = true

                rule {
                    minBound(95)
                }
            }
        }
    }
}
