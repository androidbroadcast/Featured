package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeCompilation
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.konan.target.Family
import java.io.File

internal fun wireIosInspector(project: Project) {
    val kotlin =
        requireNotNull(project.extensions.findByType(KotlinMultiplatformExtension::class.java)) {
            "inspector.iosDebug requires a Kotlin Multiplatform project"
        }
    var enabled = false
    kotlin.targets.withType(KotlinNativeTarget::class.java).all { target ->
        if (target.konanTarget.family != Family.IOS) return@all
        val main = target.compilations.getByName("main")
        val debug by lazy { createIosDebug(project, main) }
        target.binaries.withType(Framework::class.java).all { framework ->
            if (framework.buildType == NativeBuildType.DEBUG) {
                require(framework.compilation == main) { "inspector.iosDebug expects a framework built from the main compilation" }
                framework.compilation = debug
                // The application API must still be visible to Swift when the debug KLIB is the root.
                framework.export(main.output.classesDirs)
                enabled = true
            }
        }
    }
    project.afterEvaluate { require(enabled) { "inspector.iosDebug requires a debug iOS framework" } }
}

internal fun createIosDebug(
    project: Project,
    main: KotlinNativeCompilation,
    compilation: String = "debug",
    inspector: Boolean = true,
    overrides: Boolean = true,
): KotlinNativeCompilation {
    val debug = main.target.compilations.create(compilation)
    val sources = debug.defaultSourceSet
    val name = sources.name
    // The compilation includes APIs inherited from commonMain and iosMain. Kotlin/Native checks
    // framework exports against this configuration, even when the KLIB is on the compiler path.
    val configurations = project.configurations
    configurations
        .getByName(sources.apiConfigurationName)
        .extendsFrom(configurations.getByName(main.apiConfigurationName))
    configurations
        .getByName(sources.implementationConfigurationName)
        .extendsFrom(configurations.getByName(main.defaultSourceSet.implementationConfigurationName))
    sources.dependencies {
        api(main.output.classesDirs)
        if (inspector) implementation("dev.androidbroadcast.featured:featured-inspector:$featuredVersion")
        if (overrides) implementation("dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
    }

    // The target source set alone omits implementation dependencies inherited from commonMain and iosMain.
    // Include the resolved main graph both in discovery and in the actual debug compilation and link.
    debug.compileDependencyFiles += main.compileDependencyFiles
    sources.kotlin.srcDir("src/iosDebug/kotlin")
    if (!inspector) return debug
    val libraries = debug.compileDependencyFiles
    val compiler =
        configurations.detachedConfiguration(
            project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:${project.getKotlinPluginVersion()}"),
        )
    val suffix = name.replaceFirstChar { it.uppercase() }
    val output = project.layout.buildDirectory.dir("generated/featuredInspector/$name")
    val friends = project.layout.buildDirectory.file("featured/$name/inspector-friends.txt")
    val generate =
        project.tasks.register("generateFeaturedInspector$suffix", GenerateNativeInspector::class.java) {
            it.group = "featured"
            it.klibs.from(libraries)
            it.readerClasspath.from(compiler)
            it.sources.set(output)
            it.friendIndices.set(friends)
        }
    sources.kotlin.srcDir(generate.flatMap { it.sources })
    // Only the debug compilation gets friend access to KLIBs that declare internal groups.
    val friendOptions =
        generate.flatMap { it.friendIndices }.zip(libraries.elements) { index, entries ->
            val files = entries.toList()
            val paths = index.asFile.readLines().map { files[it.toInt()].asFile.absolutePath }
            if (paths.isEmpty()) emptyList() else listOf("-friend-modules=" + paths.joinToString(File.pathSeparator))
        }
    debug.compileTaskProvider.configure { it.compilerOptions.freeCompilerArgs.addAll(friendOptions) }
    return debug
}
