package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

internal fun wireDesktopInspector(
    project: Project,
    mainClass: String?,
    inspector: Boolean = true,
    overrides: Boolean = true,
) {
    val jvm = project.extensions.findByType(KotlinJvmProjectExtension::class.java)
    if (jvm != null) {
        // On plain Kotlin/JVM the Java source set creates its matching Kotlin compilation.
        project.extensions.getByType(SourceSetContainer::class.java).maybeCreate("debug")
        configureDesktop(project, jvm.target.compilations.getByName("debug"), mainClass, inspector, overrides)
        return
    }

    val kotlin =
        requireNotNull(project.extensions.findByType(KotlinMultiplatformExtension::class.java)) {
            "inspector.desktopDebug requires a Kotlin/JVM or Kotlin Multiplatform project"
        }
    val targets = kotlin.targets.withType(KotlinJvmTarget::class.java)
    targets.all { target ->
        configureDesktop(project, target.compilations.maybeCreate("debug"), mainClass, inspector, overrides)
    }
    project.afterEvaluate { require(targets.isNotEmpty()) { "inspector.desktopDebug requires a JVM target" } }
}

private fun configureDesktop(
    project: Project,
    debug: KotlinCompilation<*>,
    mainClass: String?,
    inspector: Boolean,
    overrides: Boolean,
) {
    val main = debug.target.compilations.getByName("main")
    debug.associateWith(main)
    val sourceSet = debug.defaultSourceSet
    val name = sourceSet.name
    val output = project.layout.buildDirectory.dir("generated/featuredInspector/$name")
    val jar = project.layout.buildDirectory.file("featured/$name/inspector.jar")
    val runtime = checkNotNull(debug.runtimeDependencyFiles)
    // The main classes carry the app's local declarations. Only the debug entry point sees the UI.
    val bindings = project.files()
    if (inspector) {
        val check = verifyKeys(project, name, project.files(runtime, main.output.classesDirs))
        val generate = jvmInspector(project, name, check)
        generate.configure {
            it.sources.set(output)
            it.groupsJar.set(jar)
        }
        bindings.from(generate.flatMap { it.groupsJar })
        sourceSet.kotlin.srcDir(generate.flatMap { it.sources })
    }
    sourceSet.dependencies {
        if (inspector) {
            implementation("dev.androidbroadcast.featured:featured-inspector:$featuredVersion")
            compileOnly(bindings)
        }
        if (overrides) implementation("dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
    }
    val application = project.extensions.findByType(JavaApplication::class.java)
    project.tasks.register("runFeaturedDebug", JavaExec::class.java) {
        it.group = "application"
        it.description = "Run the desktop application with its debug-only Featured inspector."
        if (mainClass != null) it.mainClass.set(mainClass) else application?.let { app -> it.mainClass.convention(app.mainClass) }
        it.classpath(debug.output.allOutputs, bindings, main.output.allOutputs, runtime)
    }
}
