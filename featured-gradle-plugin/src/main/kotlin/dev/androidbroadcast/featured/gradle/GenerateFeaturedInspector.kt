package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

internal fun jvmInspector(
    project: Project,
    name: String,
    check: TaskProvider<VerifyFeaturedKeys>,
    allowOverrides: Boolean,
): TaskProvider<GenerateFeaturedInspector> {
    val index = project.layout.buildDirectory.file("featured/$name/inspector-groups.txt")
    check.configure { it.inspectorIndex.set(index) }
    val suffix = name.replaceFirstChar { it.uppercase() }
    return project.tasks.register("generateFeaturedInspector$suffix", GenerateFeaturedInspector::class.java) {
        it.group = "featured"
        it.dependencyGroups.set(check.flatMap { task -> task.inspectorIndex })
        it.schema.set(check.flatMap { task -> task.schema })
        it.localGroups.convention(emptyList())
        it.allowOverrides.set(allowOverrides)
    }
}

@CacheableTask
public abstract class GenerateFeaturedInspector : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val dependencyGroups: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val schema: RegularFileProperty

    @get:Input public abstract val localGroups: ListProperty<String>

    @get:Input public abstract val allowOverrides: Property<Boolean>

    @get:OutputFile public abstract val groupsJar: RegularFileProperty

    @get:OutputDirectory public abstract val sources: DirectoryProperty

    @TaskAction
    public fun generate() {
        val groups = dependencyGroups.get().asFile.readLines() + localGroups.get()
        val output = groupsJar.get().asFile
        JarOutputStream(output.outputStream().buffered()).use { jar ->
            jar.putNextEntry(JarEntry("$GROUPS_CLASS.class").apply { time = 0 })
            jar.write(inspectorGroupsBytecode(groups))
        }
        sources
            .get()
            .file("GeneratedFeaturedInspector.kt")
            .asFile
            .writeText(inspectorScreen(allowOverrides.get()) + inspectorDeclarations(schema.get().asFile.readLines(), "private"))
    }
}

internal fun inspectorScreen(allowOverrides: Boolean): String =
    """
    package dev.androidbroadcast.featured.inspector

    import androidx.compose.runtime.Composable
    import androidx.compose.runtime.remember
    import androidx.compose.ui.Modifier
    import dev.androidbroadcast.featured.ConfigValues

    @OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)
    @Composable
    internal fun FeatureFlagsDebugScreen(
        configValues: ConfigValues,
        modifier: Modifier = Modifier,
    ) {
        val groups = remember { GeneratedInspectorGroups.groups() }
        val declarations = remember { generatedInspectorDeclarations() }
        FeatureFlagsDebugScreen(configValues, groups, modifier, allowOverrides = $allowOverrides, declarations = declarations)
    }
    """.trimIndent()

// Keep code names in the QA output only. Values, effective defaults and policies always
// come from the selected groups, including declarations from binaries without a schema.
internal fun inspectorDeclarations(
    rows: List<String>,
    visibility: String,
): String =
    buildString {
        val chunks =
            rows
                .filterNot { it.isCatalogRow() }
                .map(FlagSchema::read)
                .sortedBy { it.key }
                .chunked(128)
        appendLine()
        appendLine()
        appendLine("@dev.androidbroadcast.featured.FeaturedInternalApi")
        appendLine("$visibility fun generatedInspectorDeclarations(): Map<String, InspectorDeclaration> = buildMap {")
        for (index in chunks.indices) appendLine("    declarations$index()")
        appendLine("}")
        // Bound the size of each generated method even for large applications.
        chunks.forEachIndexed { index, fields ->
            appendLine()
            appendLine("@dev.androidbroadcast.featured.FeaturedInternalApi")
            appendLine("private fun MutableMap<String, InspectorDeclaration>.declarations$index() {")
            for (field in fields) {
                val description = field.description?.quoted() ?: "null"
                appendLine(
                    "    put(${field.key.quoted()}, InspectorDeclaration(${field.path.quoted()}, ${field.getter.quoted()}, $description))",
                )
            }
            appendLine("}")
        }
    }

internal fun inspectorLabels(groups: Collection<String>): Map<String, String> {
    val names = groups.groupingBy { it.substringAfterLast('/') }.eachCount()
    return groups.sorted().associateWith { group ->
        val name = group.substringAfterLast('/')
        if (names[name] == 1) name else group.replace('/', '.')
    }
}

private const val GROUPS_CLASS = "dev/androidbroadcast/featured/inspector/GeneratedInspectorGroups"
private const val MAP = "java/util/LinkedHashMap"

// Link the actual Kotlin objects selected by Gradle, including internal groups and transitive
// implementation dependencies that aren't on the application's Kotlin compile classpath.
private fun inspectorGroupsBytecode(groups: List<String>): ByteArray {
    val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
    writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, GROUPS_CLASS, null, "java/lang/Object", null)
    val method =
        writer.visitMethod(
            Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
            "groups",
            "()Ljava/util/Map;",
            "()Ljava/util/Map<Ljava/lang/String;Ldev/androidbroadcast/featured/ConfigGroup<*>;>;",
            null,
        )
    with(method) {
        visitCode()
        visitTypeInsn(Opcodes.NEW, MAP)
        visitInsn(Opcodes.DUP)
        visitMethodInsn(Opcodes.INVOKESPECIAL, MAP, "<init>", "()V", false)
        for ((group, label) in inspectorLabels(groups)) {
            visitInsn(Opcodes.DUP)
            visitLdcInsn(label)
            visitFieldInsn(Opcodes.GETSTATIC, group, "INSTANCE", "L$group;")
            visitMethodInsn(Opcodes.INVOKEVIRTUAL, MAP, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false)
            visitInsn(Opcodes.POP)
        }
        visitInsn(Opcodes.ARETURN)
        visitMaxs(0, 0)
        visitEnd()
    }
    writer.visitEnd()
    return writer.toByteArray()
}
