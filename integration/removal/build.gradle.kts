plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary) apply false
    alias(libs.plugins.androidApplication) apply false
    id("dev.androidbroadcast.featured") apply false
}

kotlin {
    jvmToolchain(17)
    jvm()
    if (providers.gradleProperty("apple").isPresent) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach {
            it.binaries.framework {
                baseName = "Removal"
                isStatic = false
            }
        }
    }
    sourceSets.commonMain.dependencies {
        implementation(project(":feature"))
    }
}

val shrinker by configurations.creating
dependencies { shrinker(libs.proguard) }

tasks.register<Sync>("desktopInputs") {
    from(tasks.named("jvmJar"), configurations.named("jvmRuntimeClasspath"))
    into(layout.buildDirectory.dir("desktop"))
    into("tools") { from(shrinker) }
}
