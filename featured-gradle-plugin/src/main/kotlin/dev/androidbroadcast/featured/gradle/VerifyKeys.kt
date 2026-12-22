package dev.androidbroadcast.featured.gradle

import com.android.build.api.variant.Variant
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.CompileClasspath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import java.util.zip.ZipFile

internal fun verifyKeys(
    project: Project,
    variant: Variant,
    extension: FeaturedExtension,
) {
    val owner = project.path
    val artifacts =
        variant.runtimeConfiguration.incoming
            .artifactView { view ->
                view.attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "android-classes-jar")
            }.files
    val local =
        project.provider {
            extension.groups.flatMap { group -> group.flags.map { it.key to "$owner:${group.name}.${it.name}" } }.toMap()
        }
    val suffix = variant.name.replaceFirstChar { it.uppercase() }
    val report = project.layout.buildDirectory.file("featured/${variant.name}/keys.txt")
    val check =
        project.tasks.register("verifyFeaturedKeys$suffix", VerifyFeaturedKeys::class.java) {
            it.local.set(local)
            it.classpath.from(artifacts)
            it.report.set(report)
        }
    variant.lifecycleTasks.registerPreBuild(check)
}

@CacheableTask
public abstract class VerifyFeaturedKeys : DefaultTask() {
    @get:CompileClasspath public abstract val classpath: ConfigurableFileCollection

    @get:Input public abstract val local: MapProperty<String, String>

    @get:OutputFile public abstract val report: RegularFileProperty

    @TaskAction
    public fun verify() {
        val owners = local.get().toMutableMap()
        for (file in classpath.files) {
            fun index(bytes: ByteArray) {
                readKeys(bytes) { key, producer ->
                    val old = owners.put(key, producer)
                    require(old == null) { "Duplicate Featured key '$key': $old and $producer (in ${file.name})" }
                }
            }
            if (file.isDirectory) {
                file.walkTopDown().filter { it.extension == "class" }.forEach { index(it.readBytes()) }
            } else {
                ZipFile(file).use { zip ->
                    zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
                        zip.getInputStream(entry).use { index(it.readBytes()) }
                    }
                }
            }
        }
        report.get().asFile.writeText(owners.toSortedMap().entries.joinToString("\n"))
    }
}

internal fun readKeys(
    bytes: ByteArray,
    accept: (String, String) -> Unit,
) {
    val reader = ClassReader(bytes)
    reader.accept(
        object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(
                descriptor: String,
                visible: Boolean,
            ): AnnotationVisitor? {
                if (descriptor != "Ldev/androidbroadcast/featured/FeaturedKeys;") return null
                return object : AnnotationVisitor(Opcodes.ASM9) {
                    var owner = reader.className
                    val keys = mutableListOf<String>()

                    override fun visit(
                        name: String?,
                        value: Any,
                    ) {
                        if (name == "owner") owner = value as String
                    }

                    override fun visitArray(name: String?): AnnotationVisitor? {
                        if (name != "keys") return null
                        return object : AnnotationVisitor(Opcodes.ASM9) {
                            override fun visit(
                                name: String?,
                                value: Any,
                            ) {
                                keys += value as String
                            }
                        }
                    }

                    override fun visitEnd() {
                        keys.forEach { accept(it, owner) }
                    }
                }
            }
        },
        ClassReader.SKIP_CODE or ClassReader.SKIP_FRAMES or ClassReader.SKIP_DEBUG,
    )
}
