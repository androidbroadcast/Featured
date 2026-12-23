package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.CompileClasspath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import java.util.zip.ZipFile

internal fun verifyKeys(
    project: Project,
    name: String,
    artifacts: FileCollection,
    extension: FeaturedExtension? = null,
): TaskProvider<VerifyFeaturedKeys> {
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
    val bound = project.provider { extension?.product != null }
    return project.tasks.register("verifyFeaturedKeys$suffix", VerifyFeaturedKeys::class.java) {
        it.local.set(local)
        it.classpath.from(artifacts)
        it.report.set(report)
        it.localSchema.set(declarations)
        it.application.set(extension != null)
        it.policies.set(bound)
        it.schema.set(schema)
    }
}

@CacheableTask
public abstract class VerifyFeaturedKeys : DefaultTask() {
    @get:CompileClasspath public abstract val classpath: ConfigurableFileCollection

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
        val groups = if (collectInspectorGroups) sortedSetOf<String>() else null
        val metadata = localSchema.get().toMutableList()
        val bound = policies.get()
        val application = application.get()
        for (file in classpath.files) {
            fun index(bytes: ByteArray) {
                readKeys(bytes, groups, { rows, group, keys, owner ->
                    if (bound || rows.isNotEmpty()) {
                        validateSchema(rows, group, keys, owner)
                        metadata.addAll(rows)
                    }
                }, applicationArtifact = if (application) file.name else null) { key, producer ->
                    owners.claimKey(key, producer, file.name)
                }
            }
            if (file.isDirectory) {
                file.walkTopDown().filter { it.extension == "class" }.forEach { index(it.readBytes()) }
            } else if (file.isFile && file.extension in setOf("jar", "zip")) {
                ZipFile(file).use { zip ->
                    zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
                        zip.getInputStream(entry).use { index(it.readBytes()) }
                    }
                }
            }
        }
        if (application && !bound) {
            val missing = metadata.asSequence().map(FlagSchema::read).firstOrNull { it.category != null }
            require(missing == null) { "Missing featured.policies in $path for ${missing?.path}" }
        }
        schema.get().asFile.writeText(metadata.sorted().joinToString("\n"))
        report.get().asFile.writeText(owners.toSortedMap().entries.joinToString("\n"))
        if (groups != null) inspectorIndex.get().asFile.writeText(groups.joinToString("\n"))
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

internal fun readKeys(
    bytes: ByteArray,
    inspectorGroups: MutableSet<String>? = null,
    schema: ((List<String>, String, List<String>, String) -> Unit)? = null,
    applicationArtifact: String? = null,
    accept: (String, String) -> Unit,
) {
    val reader = ClassReader(bytes)
    if (applicationArtifact != null) {
        require(!reader.className.startsWith(linkPrefix)) {
            "Prelinked Featured policy in $applicationArtifact (${reader.className}). Depend on the original library"
        }
    }
    reader.accept(
        object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(
                descriptor: String,
                visible: Boolean,
            ): AnnotationVisitor? {
                if (descriptor != "Ldev/androidbroadcast/featured/FeaturedKeys;") return null
                inspectorGroups?.add(reader.className)
                return object : AnnotationVisitor(Opcodes.ASM9) {
                    var owner = reader.className
                    val keys = mutableListOf<String>()
                    val rows = mutableListOf<String>()

                    override fun visit(
                        name: String?,
                        value: Any,
                    ) {
                        if (name == "owner") owner = value as String
                    }

                    override fun visitArray(name: String?): AnnotationVisitor? {
                        val values =
                            when (name) {
                                "keys" -> keys
                                "schema" -> rows
                                else -> return null
                            }
                        return object : AnnotationVisitor(Opcodes.ASM9) {
                            override fun visit(
                                name: String?,
                                value: Any,
                            ) {
                                values += value as String
                            }
                        }
                    }

                    override fun visitEnd() {
                        keys.forEach { accept(it, owner) }
                        schema?.invoke(rows, reader.className, keys, owner)
                    }
                }
            }
        },
        ClassReader.SKIP_CODE or ClassReader.SKIP_FRAMES or ClassReader.SKIP_DEBUG,
    )
}

private val linkPrefix = LINK_PACKAGE.replace('.', '/') + "/"
