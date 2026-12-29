package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider

internal fun applicationPolicy(
    project: Project,
    output: String,
    profile: ProductProfile,
    schema: Provider<RegularFile>,
    native: Boolean = false,
): TaskProvider<GenerateApplicationPolicy> {
    val directory = project.layout.buildDirectory.dir("featured/$output")
    val owner = project.path
    val extension = project.extensions.getByType(FeaturedExtension::class.java)
    val known = extension.product?.profileNames.orEmpty()
    val oldRules = project.layout.projectDirectory.file("src/featured/${profile.name}/Rules.kt")
    require(!oldRules.asFile.exists()) { "Migrate ${oldRules.asFile} to featured.config before building $output" }
    val suffix = output.replaceFirstChar { it.uppercase() }
    return project.tasks.register("generateFeaturedPolicy$suffix", GenerateApplicationPolicy::class.java) {
        it.group = "featured"
        it.context.set("$owner / $output / ${profile.name}")
        it.profileName.set(profile.name)
        it.allowed.set(profile.allowed)
        it.known.set(known)
        it.localCatalog.set(project.provider { extension.catalog.rows(owner) })
        it.schema.set(schema)
        it.report.set(directory.map { dir -> dir.file("policy.txt") })
        it.decisions.set(directory.map { dir -> dir.file("policy.json") })
        if (native) {
            it.sources.set(directory.map { dir -> dir.dir("bindings") })
        } else {
            it.jar.set(directory.map { dir -> dir.file("bindings.jar") })
        }
    }
}

@CacheableTask
public abstract class GenerateApplicationPolicy : DefaultTask() {
    @get:Input public abstract val context: Property<String>

    @get:Input public abstract val profileName: Property<String>

    @get:Input public abstract val allowed: MapProperty<String, List<FlagMode>>

    @get:Input public abstract val localCatalog: ListProperty<String>

    @get:Input public abstract val known: SetProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val schema: RegularFileProperty

    @get:OutputFile public abstract val report: RegularFileProperty

    @get:OutputFile public abstract val decisions: RegularFileProperty

    @get:Optional
    @get:OutputFile
    public abstract val jar: RegularFileProperty

    @get:Optional
    @get:OutputDirectory
    public abstract val sources: DirectoryProperty

    @TaskAction
    public fun generate() {
        val (catalog, rows) =
            schema
                .get()
                .asFile
                .readLines()
                .partition { it.isCatalogRow() }
        val fields = rows.map(FlagSchema::read)
        val selections = selectCatalog(fields, catalog + localCatalog.get(), profileName.get(), known.get(), context.get(), allowed.get())
        decisions.get().asFile.writeText(policyReport(context.get(), fields, selections))
        val modes = selections.mapValues { it.value.mode }
        if (jar.isPresent) writeBindings(jar.get().asFile, modes)
        if (sources.isPresent) {
            sources
                .get()
                .file("ApplicationPolicy.kt")
                .asFile
                .writeText(nativeBindings(modes))
        }
        report.get().asFile.writeText(
            buildString {
                appendLine(context.get())
                for (field in fields.filter { it.type == "Boolean" }.sortedBy { it.key }) {
                    val selection = selections[field.symbol]
                    val result = selection?.mode?.let { "${it.decision} ${it.display(field.default)} from ${selection.source}" }
                    appendLine("${field.path} [${field.key}] ${result ?: "producer"}")
                }
            },
        )
    }
}
