package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * A method body can start calling a policy even when the class ABI is unchanged.
 * Scan the runtime classpath once. Only changes to the normalized index invalidate
 * key verification, generated bindings and the inspector.
 */
@CacheableTask
public abstract class IndexFeaturedClasspath : DefaultTask() {
    @get:Classpath public abstract val classpath: ConfigurableFileCollection

    @get:Input public abstract val application: Property<Boolean>

    @get:Optional
    @get:Input
    public abstract val unboundOutput: Property<String>

    // A classpath fingerprint ignores archive names. They appear in diagnostics.
    @get:Input public val names: List<String> get() = classpath.files.map { it.name }

    @get:OutputFile public abstract val index: RegularFileProperty

    @TaskAction
    public fun collect() {
        val records = ClasspathIndex()
        val checkApplication = application.get()
        val provided = mutableSetOf<String>()
        for (file in classpath.files) {
            fun indexClass(bytes: ByteArray) {
                records.scan(bytes, file.name, checkApplication, provided)
            }
            if (file.isDirectory) {
                file.walkTopDown().filter { it.extension == "class" }.forEach { indexClass(it.readBytes()) }
            } else if (file.isFile && file.extension in setOf("jar", "zip")) {
                ZipFile(file).use { zip ->
                    zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
                        zip.getInputStream(entry).use { indexClass(it.readBytes()) }
                    }
                }
            }
        }
        if (unboundOutput.isPresent) {
            records.required.entries.firstOrNull { it.key !in provided }?.let { (symbol, origin) ->
                val plugin = if (checkApplication) "dev.androidbroadcast.featured.application" else "dev.androidbroadcast.featured"
                error(
                    "Missing Featured policy binding $LINK_PACKAGE.$symbol for ${unboundOutput.get()} " +
                        "referenced by $origin. Apply '$plugin' here.",
                )
            }
        }
        records.write(index.get().asFile)
    }
}

internal data class BinaryGroup(
    val artifact: String,
    val name: String,
    val owner: String,
    val keys: List<String>,
    val rows: List<String>,
)

internal class ClasspathIndex {
    val groups = mutableListOf<BinaryGroup>()
    val required = sortedMapOf<String, String>()

    fun verifyLinks(
        declarations: List<FlagSchema>,
        output: String,
    ) {
        val symbols = declarations.filter { it.catalog }.mapTo(mutableSetOf()) { it.symbol }
        for ((symbol, origin) in required) {
            require(symbol in symbols) {
                "Missing Featured schema for $LINK_PACKAGE.$symbol referenced by $origin in $output. " +
                    "Keep FeaturedKeys binary annotations or rebuild the producer with the matching plugin"
            }
        }
    }

    // Keys may contain delimiters, newlines and non-ASCII text. The strings originate
    // in the class file constant pool and use the same modified UTF-8 encoding.
    fun write(file: File) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(groups.size)
            for (group in groups.sortedWith(compareBy({ it.artifact }, { it.name }, { it.owner }))) {
                out.writeUTF(group.artifact)
                out.writeUTF(group.name)
                out.writeUTF(group.owner)
                out.writeInt(group.keys.size)
                group.keys.forEach(out::writeUTF)
                out.writeInt(group.rows.size)
                group.rows.forEach(out::writeUTF)
            }
            out.writeInt(required.size)
            required.forEach { (symbol, origin) ->
                out.writeUTF(symbol)
                out.writeUTF(origin)
            }
        }
    }

    companion object {
        fun read(file: File): ClasspathIndex =
            DataInputStream(file.inputStream().buffered()).use { input ->
                val result = ClasspathIndex()
                repeat(input.readInt()) {
                    result.groups +=
                        BinaryGroup(
                            input.readUTF(),
                            input.readUTF(),
                            input.readUTF(),
                            List(input.readInt()) { input.readUTF() },
                            List(input.readInt()) { input.readUTF() },
                        )
                }
                repeat(input.readInt()) {
                    result.required[input.readUTF()] = input.readUTF()
                }
                result
            }
    }
}

internal fun ClasspathIndex.scan(
    bytes: ByteArray,
    artifact: String,
    application: Boolean,
    provided: MutableSet<String>? = null,
) {
    val reader = ClassReader(bytes)
    if (reader.className.startsWith(linkPrefix)) {
        require(!application) {
            "Prelinked Featured policy in $artifact (${reader.className}). Depend on the original library"
        }
        // Generated implementations are synthetic. Compile-only signatures throw on first use.
        if (reader.access and Opcodes.ACC_SYNTHETIC != 0) provided?.add(reader.className.removePrefix(linkPrefix))
    }
    val methods =
        if (reader.referencesLinkPackage()) {
            object : MethodVisitor(Opcodes.ASM9) {
                override fun visitMethodInsn(
                    opcode: Int,
                    owner: String,
                    name: String,
                    descriptor: String,
                    isInterface: Boolean,
                ) {
                    if (!owner.startsWith(linkRoot)) return
                    require(
                        owner.startsWith(linkPrefix) && opcode == Opcodes.INVOKESTATIC &&
                            !isInterface &&
                            when (descriptor) {
                                "()I" -> name == "decision" || name == "base"
                                "()Ljava/lang/String;" -> name == "resolver" || name == "remote"
                                else -> false
                            },
                    ) { "Unsupported Featured link $owner.$name$descriptor in ${reader.className}" }
                    required.putIfAbsent(owner.removePrefix(linkPrefix), "$artifact (${reader.className})")
                }
            }
        } else {
            null
        }
    reader.accept(
        object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor? = methods

            override fun visitAnnotation(
                descriptor: String,
                visible: Boolean,
            ): AnnotationVisitor? {
                if (descriptor != "Ldev/androidbroadcast/featured/FeaturedKeys;") return null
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
                        groups += BinaryGroup(artifact, reader.className, owner, keys, rows)
                    }
                }
            }
        },
        ClassReader.SKIP_FRAMES or ClassReader.SKIP_DEBUG or (if (methods == null) ClassReader.SKIP_CODE else 0),
    )
}

// Only inspect instructions in classes with a link owner in the constant pool.
// A string literal or an unused constant pool entry alone does not require a binding.
private fun ClassReader.referencesLinkPackage(): Boolean {
    val buffer = CharArray(maxStringLength)
    for (i in 1 until itemCount) {
        val offset = getItem(i)
        if (offset > 0 && readByte(offset - 1) == 7 && readUTF8(offset, buffer).startsWith(linkRoot)) return true
    }
    return false
}

private val linkRoot = LINK_PACKAGE.substringBeforeLast('.').replace('.', '/') + "/"
private val linkPrefix = LINK_PACKAGE.replace('.', '/') + "/"
