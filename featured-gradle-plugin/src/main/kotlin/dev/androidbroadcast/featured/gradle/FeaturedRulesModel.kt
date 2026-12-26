package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.plugins.ide.idea.model.IdeaModel
import java.util.concurrent.Callable

/** A profile may be shared across outputs. Only common paths are safe to offer in its Rules.kt. */
@CacheableTask
public abstract class GenerateFeaturedRulesApi : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val schemas: ConfigurableFileCollection

    @get:OutputDirectory public abstract val directory: DirectoryProperty

    @TaskAction
    public fun generate() {
        val paths =
            schemas.files
                .map { file ->
                    file
                        .readLines()
                        .map(FlagSchema::read)
                        .filter { it.type == "Boolean" }
                        .map { it.path }
                        .toSet()
                }.reduce { left, right -> left.intersect(right) }
        directory
            .get()
            .file("RulesApi.kt")
            .asFile
            .writeText(productRulesApi(paths.sorted(), executable = false))
    }
}

internal class FeaturedRulesModel(
    project: Project,
    profile: String,
) {
    private val suffix = profile.replaceFirstChar { it.uppercase() }
    private val directory = project.layout.buildDirectory.dir("featured/rules/$profile/rules-api")
    private val generator =
        project.tasks.register("prepareFeaturedRules$suffix", GenerateFeaturedRulesApi::class.java) {
            it.group = "featured"
            it.description = "Generate editor types for the $profile rules without executing the rules."
            it.directory.set(directory)
        }
    private var outputs = 0

    init {
        val root = project.layout.projectDirectory.dir("src/featured/$profile")
        // A separate source set gives each configure() and Flags tree its own namespace.
        // Never attach either directory to an application variant or a published compilation.
        val sourceSet = project.extensions.getByType(SourceSetContainer::class.java).create("featuredRules$suffix")
        val sources = sourceSet.extensions.findByName("kotlin") as? SourceDirectorySet ?: sourceSet.java
        sources.setSrcDirs(listOf(root, generator.flatMap { it.directory }))
        sources.include("Rules.kt", "RulesApi.kt")
        project.pluginManager.withPlugin("idea") {
            val module = project.extensions.getByType(IdeaModel::class.java).module
            module.sourceDirs.add(root.asFile)
            module.sourceDirs.add(directory.get().asFile)
            module.generatedSourceDirs.add(directory.get().asFile)
        }
        project.tasks
            .matching { it.name == "prepareKotlinIdeaImport" || it.name == "ideaModule" }
            .configureEach { it.dependsOn(generator) }
    }

    fun add(
        schema: Provider<RegularFile>,
        policy: TaskProvider<GenerateApplicationPolicy>,
    ) {
        outputs++
        generator.configure { it.schemas.from(schema) }
        // A normal single-output build also refreshes completion. Shared profiles
        // must never force an unrelated variant or another platform to compile.
        policy.configure {
            it.dependsOn(Callable { if (outputs == 1) listOf(generator) else emptyList() })
        }
    }
}
