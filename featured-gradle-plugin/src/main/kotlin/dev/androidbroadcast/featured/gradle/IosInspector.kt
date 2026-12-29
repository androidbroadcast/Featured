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
    framework: Framework? = null,
    profile: ProductProfile? = null,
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
        if (inspector) {
            implementation("dev.androidbroadcast.featured:featured-inspector:$featuredVersion") {
                if (!overrides) exclude(mapOf("module" to "featured-overrides"))
            }
        }
        if (overrides) implementation("dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
    }

    // The target source set alone omits implementation dependencies inherited from commonMain and iosMain.
    // Include the resolved main graph both in discovery and in the actual debug compilation and link.
    debug.compileDependencyFiles += main.compileDependencyFiles
    sources.kotlin.srcDir("src/iosDebug/kotlin")
    val editor = profile?.enableEditor == true
    if (!inspector && !editor) return debug
    val libraries = debug.compileDependencyFiles
    val compiler =
        configurations.detachedConfiguration(
            project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:${project.getKotlinPluginVersion()}"),
        )
    val suffix = name.replaceFirstChar { it.uppercase() }
    val output = project.layout.buildDirectory.dir("generated/featuredInspector/$name")
    val friends = project.layout.buildDirectory.file("featured/$name/inspector-friends.txt")
    val extension = project.extensions.getByType(FeaturedExtension::class.java)
    val owner = project.path
    val product = main.target.name + framework?.name.orEmpty().replaceFirstChar { it.uppercase() }
    val generate =
        project.tasks.register("generateFeaturedInspector$suffix", GenerateNativeInspector::class.java) {
            it.group = "featured"
            it.klibs.from(libraries)
            it.readerClasspath.from(compiler)
            it.sources.set(output)
            it.friendIndices.set(friends)
            it.screen.set(inspector)
            it.localCatalog.set(project.provider { extension.catalog.rows(owner) })
            it.profileName.set(profile?.name.orEmpty())
            it.buildOutput.set("$owner / $product")
        }
    // Only this generated catalog can reference internal declarations from other
    // modules. Never grant the application's iosDebug sources these friend paths.
    val catalog = main.target.compilations.create("${compilation}InspectorCatalog")
    catalog.defaultSourceSet.kotlin.setSrcDirs(listOf(generate.flatMap { it.sources }))
    // Native otherwise puts the inspector's implementation dependencies on the
    // user compiler path. Keep the optional writer private to the final link.
    if (!overrides) {
        catalog.defaultSourceSet.dependencies {
            implementation("dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
        }
        val linkOnly = catalog.compileDependencyFiles
        requireNotNull(framework).linkTaskProvider.configure { it.libraries.from(linkOnly) }
        catalog.compileDependencyFiles = libraries + linkOnly
    } else {
        catalog.compileDependencyFiles = libraries
    }
    val friendOptions =
        generate.flatMap { it.friendIndices }.zip(libraries.elements) { index, entries ->
            val files = entries.toList()
            val paths = index.asFile.readLines().map { files[it.toInt()].asFile.absolutePath }
            if (paths.isEmpty()) emptyList() else listOf("-friend-modules=" + paths.joinToString(File.pathSeparator))
        }
    catalog.compileTaskProvider.configure { it.compilerOptions.freeCompilerArgs.addAll(friendOptions) }
    debug.compileDependencyFiles += catalog.output.classesDirs
    val screen =
        project.tasks.register("generateFeaturedInspectorScreen$suffix", GenerateConfigParamTask::class.java) {
            it.outputDir.set(project.layout.buildDirectory.dir("generated/featuredInspectorScreen/$name"))
            it.sources.set(
                buildMap {
                    if (inspector) put("FeaturedInspectorScreen.kt", inspectorScreen(overrides))
                    if (editor) put("GeneratedOverrideEditor.kt", overrideEditorSource(inspector))
                },
            )
        }
    sources.kotlin.srcDir(screen.flatMap { it.outputDir })
    return debug
}
