package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider

internal fun verifyKeys(
    project: Project,
    name: String,
    artifacts: FileCollection,
    extension: FeaturedExtension? = null,
    compiledApplication: Boolean = false,
): TaskProvider<VerifyFeaturedKeys> {
    // A desktop QA compilation already sees its application's compiled declarations.
    // Validate them as application inputs without adding the same DSL owners twice.
    val application = extension != null || compiledApplication
    val owner = project.path
    val local =
        project.provider {
            extension
                ?.groups
                .orEmpty()
                .flatMap { group -> group.flags.map { it.key to "$owner:${group.name}.${it.name}" } }
                .toMap()
        }
    val suffix = name.replaceFirstChar { it.uppercase() }
    val report = project.layout.buildDirectory.file("featured/$name/keys.txt")
    val schema = project.layout.buildDirectory.file("featured/$name/schema.txt")
    val declarations = project.provider { extension?.declarations().orEmpty().map { it.row() } }
    val android = project.pluginManager.hasPlugin("com.android.application")
    val bound = project.provider { compiledApplication || extension?.product != null || android }
    val binaryIndex = project.layout.buildDirectory.file("featured/$name/classpath.bin")
    val collect =
        project.tasks.register("indexFeaturedClasspath$suffix", IndexFeaturedClasspath::class.java) {
            it.classpath.from(artifacts)
            it.application.set(application)
            it.index.set(binaryIndex)
        }
    return project.tasks.register("verifyFeaturedKeys$suffix", VerifyFeaturedKeys::class.java) {
        it.local.set(local)
        it.index.set(collect.flatMap { task -> task.index })
        it.report.set(report)
        it.localSchema.set(declarations)
        it.application.set(application)
        it.policies.set(bound)
        it.schema.set(schema)
    }
}

@CacheableTask
public abstract class VerifyFeaturedKeys : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val index: RegularFileProperty

    @get:Input public abstract val local: MapProperty<String, String>

    @get:Input public abstract val localSchema: ListProperty<String>

    @get:Input public abstract val application: Property<Boolean>

    @get:Input public abstract val policies: Property<Boolean>

    @get:OutputFile public abstract val schema: RegularFileProperty

    @get:OutputFile public abstract val report: RegularFileProperty

    @get:Optional
    @get:OutputFile
    public abstract val inspectorIndex: RegularFileProperty

    @get:Input public val collectInspectorGroups: Boolean get() = inspectorIndex.isPresent

    @TaskAction
    public fun verify() {
        val owners = local.get().toMutableMap()
        val binaries = ClasspathIndex.read(index.get().asFile)
        val fields = localSchema.get().map(FlagSchema::read).toMutableList()
        val bound = policies.get()
        val (catalogs, declarations) = binaries.groups.partition { it.name.startsWith(CATALOG_PREFIX) }
        val records = catalogs.flatMap { it.rows }
        records.forEach { it.configParts() }
        for (group in declarations) {
            group.keys.forEach { owners.claimKey(it, group.owner, group.artifact) }
            if (bound || group.rows.isNotEmpty()) {
                fields += validateSchema(group.rows, group.name, group.keys, group.owner)
            }
        }
        binaries.verifyLinks(fields, path)
        if (application.get() && !bound) {
            val missing = fields.firstOrNull { it.catalog }
            require(missing == null) { "Missing featured.profiles in $path for ${missing?.path}" }
        }
        schema.get().asFile.writeText((fields.map { it.row() } + records).sorted().joinToString("\n"))
        report.get().asFile.writeText(owners.toSortedMap().entries.joinToString("\n"))
        if (collectInspectorGroups) {
            val groups = declarations.mapTo(sortedSetOf()) { it.name }
            inspectorIndex.get().asFile.writeText(groups.joinToString("\n"))
        }
    }
}

internal fun MutableMap<String, String>.claimKey(
    key: String,
    producer: String,
    artifact: String,
) {
    val old = put(key, producer)
    require(old == null) { "Duplicate Featured key '$key': $old and $producer (in $artifact)" }
}
