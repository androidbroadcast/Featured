import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    id("dev.androidbroadcast.featured.application")
}

val versionName = providers.gradleProperty("VERSION_NAME").get()
kotlin {
    jvmToolchain(17)
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    jvm().mainRun { mainClass.set("probe.desktop.MainKt") }
    sourceSets {
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation("dev.androidbroadcast.featured:featured-core:$versionName")
            implementation(libs.kotlinx.coroutines.core)
        }
        jvmTest.dependencies { implementation(libs.kotlin.testJunit) }
    }
}

featured {
    compilerPlugin { enabled = providers.gradleProperty("ir").isPresent }
    packageName = "probe.desktop"
    flags("LocalFlags") {
        "fast"(key = "local.fast", default = false) { category(FlagCategory.Experimental) }
    }
    policies {
        val qa =
            profile("local") {
                policy(FlagCategory.Experimental) { force(true) }
                policy(FlagCategory.Rollout) { dynamic() }
                inspector()
                overrides()
            }
        val prod =
            profile("distribution") {
                policy(FlagCategory.Experimental) { force(false) }
            }
        desktop("local", qa)
        desktop("distribution", prod)
    }
}

compose.desktop { application { mainClass = "probe.desktop.MainKt" } }
if (providers.gradleProperty("qaDependency").isPresent) {
    kotlin.sourceSets.named("jvmDebug") { dependencies { implementation(project(":bridge")) } }
}
tasks.named<JavaExec>("runFeaturedDebug") { mainClass.set("probe.desktop.DebugKt") }

tasks.register<JavaExec>("runPackaged") {
    classpath(tasks.named("jvmJar"), configurations.named("jvmRuntimeClasspath"))
    mainClass.set("probe.desktop.MainKt")
    args("distribution")
}
