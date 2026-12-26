import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    id("dev.androidbroadcast.featured.application")
}

val apple = providers.gradleProperty("apple").isPresent
val product = project.name
val useIr = providers.gradleProperty("ir").isPresent
val panel = providers.gradleProperty("panel").isPresent
val readOnly = providers.gradleProperty("readOnlyPanel").isPresent
if (panel) pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

kotlin {
    jvmToolchain(17)
    jvm()
    if (apple) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach {
            it.binaries.framework {
                baseName = "Removal"
                isStatic = false
            }
        }
    }
    sourceSets.commonMain.dependencies {
        if (panel) implementation(libs.compose.runtime)
        implementation(project(":bridge"))
    }
}

featured {
    compilerPlugin { enabled = useIr }
    policies {
        val local =
            profile("local") {
                policy(FlagCategory.Experimental) { dynamic() }
                policy(FlagCategory.Rollout) { dynamic() }
                if (panel) {
                    inspector()
                    if (!readOnly) overrides()
                }
            }
        val production =
            profile(product) {
                policy(FlagCategory.Experimental) { force(product == "beta") }
                policy(FlagCategory.Rollout) { dynamic() }
            }
        desktop("local", local)
        desktop("distribution", production)
        if (apple) {
            for (target in listOf("iosArm64", "iosSimulatorArm64")) {
                ios(target, "debugFramework", local)
                ios(target, "releaseFramework", production)
            }
        }
    }
}

val shrinker by configurations.creating
if (panel) {
    tasks.named<JavaExec>("runFeaturedDebug") { mainClass.set("probe.PanelKt") }
}
dependencies { shrinker(libs.proguard) }

tasks.register<Sync>("desktopInputs") {
    from(tasks.named("jvmJar"), configurations.named("jvmRuntimeClasspath"))
    into(layout.buildDirectory.dir("desktop"))
    into("tools") { from(shrinker) }
}

val main = kotlin.jvm().compilations.getByName("main")
tasks.register<JavaExec>("run") {
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("probe.MainKt")
    args(if (product == "beta") "false" else "true")
}
