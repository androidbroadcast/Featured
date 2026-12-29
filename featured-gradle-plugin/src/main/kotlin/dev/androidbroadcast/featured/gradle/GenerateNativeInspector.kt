package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor
import org.jetbrains.kotlin.library.metadata.KlibMetadataProtoBuf
import org.jetbrains.kotlin.metadata.ProtoBuf
import org.jetbrains.kotlin.metadata.deserialization.Flags
import org.jetbrains.kotlin.metadata.deserialization.NameResolverImpl
import org.jetbrains.kotlin.protobuf.ExtensionRegistryLite
import java.io.File
import java.io.InputStream
import java.util.Properties
import java.util.zip.ZipFile
import javax.inject.Inject

@CacheableTask
public abstract class GenerateNativeInspector
    @Inject
    constructor(
        private val workers: WorkerExecutor,
    ) : DefaultTask() {
        @get:Classpath public abstract val klibs: ConfigurableFileCollection

        @get:Classpath public abstract val readerClasspath: ConfigurableFileCollection

        @get:OutputDirectory public abstract val sources: DirectoryProperty

        @get:OutputFile public abstract val friendIndices: RegularFileProperty

        @get:Input public abstract val screen: Property<Boolean>

        @get:Input public abstract val profileName: Property<String>

        @get:Input public abstract val buildOutput: Property<String>

        @get:Input public abstract val localCatalog: ListProperty<String>

        @TaskAction
        public fun generate() {
            val queue = workers.classLoaderIsolation { it.classpath.from(readerClasspath) }
            queue.submit(ReadFeaturedKlibs::class.java) {
                it.klibs.from(klibs)
                it.sources.set(sources)
                it.friendIndices.set(friendIndices)
                it.screen.set(screen)
                it.profileName.set(profileName)
                it.buildOutput.set(buildOutput)
                it.localCatalog.set(localCatalog)
            }
        }
    }

internal interface KlibInputs : WorkParameters {
    val screen: Property<Boolean>
    val profileName: Property<String>
    val buildOutput: Property<String>
    val localCatalog: ListProperty<String>
    val klibs: ConfigurableFileCollection
    val sources: DirectoryProperty
    val friendIndices: RegularFileProperty
    val schema: RegularFileProperty
    val mode: Property<String>
}

@CacheableTask
public abstract class CollectNativePolicies
    @Inject
    constructor(
        private val workers: WorkerExecutor,
    ) : DefaultTask() {
        @get:Classpath public abstract val klibs: ConfigurableFileCollection

        @get:Classpath public abstract val readerClasspath: ConfigurableFileCollection

        @get:Input public abstract val mode: Property<String>

        @get:OutputFile public abstract val schema: RegularFileProperty

        @TaskAction
        public fun collect() {
            workers.classLoaderIsolation { it.classpath.from(readerClasspath) }.submit(ReadFeaturedKlibs::class.java) {
                it.klibs.from(klibs)
                it.schema.set(schema)
                it.mode.set(mode)
            }
        }
    }

// Kotlin's metadata reader is loaded in the worker, never on a consumer's plugin classpath.
internal abstract class ReadFeaturedKlibs : WorkAction<KlibInputs> {
    override fun execute() {
        val groups = mutableSetOf<String>()
        val owners = mutableMapOf<String, String>()
        val friends = mutableSetOf<Int>()
        val metadata = mutableListOf<String>()
        val mode = parameters.mode.orNull?.let(NativePolicyMode::valueOf)
        val extensions = ExtensionRegistryLite.newInstance().apply { KlibMetadataProtoBuf.registerAllExtensions(this) }
        parameters.klibs.files.forEachIndexed { index, library ->
            library.forEachFragment(checkBinding = mode != null) { bytes ->
                val fragment = ProtoBuf.PackageFragment.parseFrom(bytes, extensions)
                val names = NameResolverImpl(fragment.strings, fragment.qualifiedNames)
                for (type in fragment.class_List) {
                    val annotations = type.getExtension(KlibMetadataProtoBuf.classAnnotation)
                    val declaration =
                        annotations.firstOrNull {
                            names.getQualifiedClassName(it.id) == "dev/androidbroadcast/featured/FeaturedKeys"
                        } ?: continue
                    val arguments = declaration.argumentList.associate { names.getString(it.nameId) to it.value }
                    val group = names.getQualifiedClassName(type.fqName)
                    val owner = names.getString(arguments.getValue("owner").stringValue)
                    if (group.startsWith(CATALOG_PREFIX)) {
                        val records = arguments.getValue("schema").arrayElementList.map { names.getString(it.stringValue) }
                        records.forEach { it.configParts() }
                        metadata.addAll(records)
                        continue
                    }
                    val keys = arguments.getValue("keys").arrayElementList.map { names.getString(it.stringValue) }
                    for (key in keys) {
                        owners.claimKey(key, owner, library.name)
                    }
                    val rows = arguments["schema"]?.arrayElementList.orEmpty().map { names.getString(it.stringValue) }
                    if (mode == NativePolicyMode.APPLICATION || rows.isNotEmpty()) {
                        val fields = validateSchema(rows, group, keys, owner)
                        require(mode != NativePolicyMode.UNBOUND || fields.none { it.catalog }) {
                            "Missing featured.profiles for $owner in ${library.name}"
                        }
                        metadata.addAll(rows)
                    }
                    groups.add(group)
                    if (Flags.VISIBILITY.get(type.flags) == ProtoBuf.Visibility.INTERNAL) friends += index
                }
            }
        }
        if (parameters.schema.isPresent) {
            parameters.schema
                .get()
                .asFile
                .writeText(metadata.sorted().joinToString("\n"))
            return
        }
        // Persist positions on the ordered classpath so cached outputs contain no machine-specific paths.
        parameters.friendIndices
            .get()
            .asFile
            .writeText(friends.joinToString("\n"))
        val screen = parameters.screen.get()
        val declarations =
            if (screen) {
                inspectorDeclarations(
                    metadata + parameters.localCatalog.get(),
                    "public",
                    parameters.buildOutput.get(),
                    parameters.profileName.get(),
                )
            } else {
                ""
            }
        parameters.sources
            .get()
            .file("GeneratedFeaturedInspector.kt")
            .asFile
            .writeText(nativeInspectorSource(groups, screen) + declarations)
    }
}

private fun File.forEachFragment(
    checkBinding: Boolean,
    accept: (ByteArray) -> Unit,
) {
    fun checkManifest(stream: InputStream) {
        val metadata = Properties().apply { stream.use { load(it) } }
        require(metadata.getProperty("unique_name") != LINK_PACKAGE) {
            "Prelinked Featured policy in $name. Depend on the original library"
        }
    }
    if (isDirectory) {
        val manifest = resolve("default/manifest")
        if (checkBinding && manifest.isFile) checkManifest(manifest.inputStream())
        resolve("default/linkdata").walkTopDown().filter { it.extension == "knm" }.forEach { accept(it.readBytes()) }
    } else if (isFile && extension == "klib") {
        ZipFile(this).use { zip ->
            if (checkBinding) zip.getEntry("default/manifest")?.let { checkManifest(zip.getInputStream(it)) }
            zip.entries().asSequence().filter { it.name.endsWith(".knm") }.forEach { entry ->
                zip.getInputStream(entry).use { accept(it.readBytes()) }
            }
        }
    }
}

internal fun nativeInspectorSource(
    groups: Collection<String>,
    screen: Boolean = true,
): String =
    buildString {
        val className = groupsClass(screen).replace('/', '.')
        appendLine("package ${className.substringBeforeLast('.')}")
        appendLine()
        appendLine("public object ${className.substringAfterLast('.') } {")
        appendLine("    public fun groups(): Map<String, dev.androidbroadcast.featured.ConfigGroup<*>> = linkedMapOf(")
        for ((group, label) in inspectorLabels(groups)) {
            appendLine("        ${label.quoted()} to ${group.replace('/', '.')},")
        }
        appendLine("    )")
        appendLine("}")
    }
