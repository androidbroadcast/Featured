package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

internal fun wireDesktopInspector(
    project: Project,
    mainClass: String?,
) {
    val jvm = project.extensions.findByType(KotlinJvmProjectExtension::class.java)
    if (jvm != null) {
        configureDesktop(project, jvm.target.compilations.getByName("main"), mainClass)
        return
    }

    val kotlin =
        requireNotNull(project.extensions.findByType(KotlinMultiplatformExtension::class.java)) {
            "inspector.desktopDebug requires a Kotlin/JVM or Kotlin Multiplatform project"
        }
    val targets = kotlin.targets.withType(KotlinJvmTarget::class.java)
    targets.all { target ->
        configureDesktop(project, target.compilations.getByName("main"), mainClass)
    }
    project.afterEvaluate { require(targets.isNotEmpty()) { "inspector.desktopDebug requires a JVM target" } }
}

internal class DesktopLaunch(
    val verification: TaskProvider<VerifyFeaturedKeys>,
    val classpath: FileCollection,
)

internal fun configureDesktop(
    project: Project,
    main: KotlinCompilation<*>,
    mainClass: String? = null,
    profile: ProductProfile? = null,
): DesktopLaunch {
    val inspector = profile?.enableInspector ?: true
    val overrides = profile?.enableOverrides ?: true
    if (project.pluginManager.hasPlugin("org.jetbrains.kotlin.jvm")) {
        // On plain Kotlin/JVM the Java source set creates its matching Kotlin compilation.
        project.extensions.getByType(SourceSetContainer::class.java).maybeCreate("debug")
    }
    val debug = main.target.compilations.maybeCreate("debug")
    debug.associateWith(main)
    val sourceSet = debug.defaultSourceSet
    val name = sourceSet.name
    val output = project.layout.buildDirectory.dir("generated/featuredInspector/$name")
    val jar = project.layout.buildDirectory.file("featured/$name/inspector.jar")
    val runtime = checkNotNull(debug.runtimeDependencyFiles)
    // Both the inspector and local policy must see precisely the QA runtime graph.
    val check = verifyKeys(project, name, project.files(runtime, main.output.classesDirs), compiledApplication = profile != null)
    val bindings = project.files()
    val generateCatalog = inspector || profile.enableEditor
    if (generateCatalog) {
        val generate = jvmInspector(project, name, check, overrides, inspector, profile, main.target.name.ifEmpty { "jvm" } + "Local")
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
        }
        if (generateCatalog) compileOnly(bindings)
        if (overrides) implementation("dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
    }
    val application = project.extensions.findByType(JavaApplication::class.java)
    val classpath = project.files(debug.output.allOutputs, bindings, main.output.allOutputs, runtime)
    project.tasks.register("runFeaturedDebug", JavaExec::class.java) {
        it.group = "application"
        it.description = "Run the desktop application with its debug-only Featured inspector."
        if (mainClass != null) it.mainClass.set(mainClass) else application?.let { app -> it.mainClass.convention(app.mainClass) }
        it.classpath(classpath)
    }
    return DesktopLaunch(check, classpath)
}
