package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

internal fun verifyUnboundDesktopOutputs(
    project: Project,
    extension: FeaturedExtension,
) {
    if (project.pluginManager.hasPlugin("application")) return

    fun check(
        main: KotlinCompilation<*>,
        prefix: String,
        jar: String,
    ) {
        val verify = verifyKeys(project, prefix, checkNotNull(main.runtimeDependencyFiles), extension)
        verify.configure { it.policies.set(false) }
        project.tasks.matching { it.name in setOf(jar, "run", "${prefix}Run") }.configureEach { it.dependsOn(verify) }
    }
    project.extensions.findByType(KotlinJvmProjectExtension::class.java)?.let {
        check(it.target.compilations.getByName("main"), "jvm", "jar")
    }
    project.extensions.findByType(KotlinMultiplatformExtension::class.java)?.let { kotlin ->
        kotlin.targets.withType(KotlinJvmTarget::class.java).forEach {
            check(it.compilations.getByName("main"), it.name, it.artifactsTaskName)
        }
    }
}

internal fun wireDesktopPolicies(
    project: Project,
    extension: FeaturedExtension,
    product: ProductPolicies,
    found: () -> Unit,
) {
    val local = requireNotNull(product.desktop["local"]) { "Missing desktop local profile" }
    val distribution = requireNotNull(product.desktop["distribution"]) { "Missing desktop distribution profile" }
    require(!distribution.enableOverrides && !distribution.enableInspector) { "QA APIs cannot be included in the desktop distribution" }

    fun configure(
        main: KotlinCompilation<*>,
        jarName: String,
        prefix: String,
    ) {
        found()
        val check =
            if (project.pluginManager.hasPlugin("application") && prefix == "jvm") {
                project.tasks.named("verifyFeaturedKeysJvm", VerifyFeaturedKeys::class.java)
            } else {
                verifyKeys(project, prefix, checkNotNull(main.runtimeDependencyFiles), extension)
            }
        val debug =
            if (local.enableOverrides || local.enableInspector) {
                configureDesktop(project, main, profile = local)
            } else {
                null
            }
        val live = applicationPolicy(project, "${prefix}Local", local, (debug?.verification ?: check).flatMap { it.schema })
        val shipped = applicationPolicy(project, "${prefix}Distribution", distribution, check.flatMap { it.schema })
        val files = project.files(live.flatMap { it.jar })
        val runtime = debug?.classpath ?: main.output.allOutputs
        val archive = project.zipTree(shipped.flatMap { it.jar })
        // Launcher tasks use the local implementation. Only the distribution implementation enters the JAR.
        project.tasks
            .withType(Jar::class.java)
            .matching { it.name == jarName }
            .configureEach { it.from(archive) }
        // Compose creates run after project evaluation and assigns the distribution
        // JAR. Configure it after that assignment, retaining its extra runtime files.
        project.afterEvaluate {
            val packaged = project.files(project.tasks.named(jarName))
            project.tasks
                .withType(JavaExec::class.java)
                .matching { it.name in setOf("run", "${prefix}Run", "runFeaturedDebug") }
                .configureEach {
                    it.classpath = project.files(files, runtime, it.classpath.minus(packaged))
                }
        }
        project.tasks
            .withType(Test::class.java)
            .matching {
                it.name in setOf("test", "${prefix}Test")
            }.configureEach { it.classpath = project.files(files, it.classpath, runtime) }
    }

    project.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val kotlin = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
        configure(kotlin.target.compilations.getByName("main"), "jar", "jvm")
    }
    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
        kotlin.targets.withType(KotlinJvmTarget::class.java).all { target ->
            configure(target.compilations.getByName("main"), target.artifactsTaskName, target.name)
        }
    }
}
