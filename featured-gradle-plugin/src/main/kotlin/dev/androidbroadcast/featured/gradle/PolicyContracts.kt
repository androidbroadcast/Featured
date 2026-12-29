package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.ClasspathNormalizer
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeCompilation
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** Only the producer compiler sees these signatures. No stub is a runtime or published dependency. */
internal fun wirePolicyContracts(
    project: Project,
    extension: FeaturedExtension,
) {
    val symbols =
        project.provider {
            extension
                .declarations()
                .filter { it.catalog }
                .map { it.symbol }
                .sorted()
        }
    val jar by lazy { jvmContracts(project, "Contracts", symbols) }
    for (plugin in listOf("org.jetbrains.kotlin.jvm", "com.android.application", "com.android.library")) {
        project.pluginManager.withPlugin(plugin) { project.dependencies.add("compileOnly", project.files(jar)) }
    }
    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val signatures by lazy {
            val output = project.layout.buildDirectory.dir("generated/featured/Contracts")
            project.tasks
                .register("generateFeaturedNativeContracts", GenerateConfigParamTask::class.java) {
                    it.outputDir.set(output)
                    it.sources.set(
                        symbols.map { names ->
                            mapOf("Contract.kt" to nativeBindings(names.associateWith { null }))
                        },
                    )
                }.flatMap { it.outputDir }
        }
        kotlin.targets.all { target ->
            when {
                target is KotlinNativeTarget -> {
                    val main = target.compilations.getByName("main")
                    val contract = policyCompilation(project, main, "featuredContract")
                    contract.defaultSourceSet.kotlin.srcDir(signatures)
                    val files = contract.output.classesDirs
                    // compileDependencyFiles is also used by the final linker. Pass signatures to the compiler only.
                    main.compileTaskProvider.configure {
                        it.inputs.files(files).withNormalizer(ClasspathNormalizer::class.java)
                        it.compilerOptions.freeCompilerArgs.addAll(
                            files.elements.map { entries ->
                                entries.flatMap { file -> listOf("-library", file.asFile.absolutePath) }
                            },
                        )
                    }
                }

                target.platformType == KotlinPlatformType.jvm || target.platformType == KotlinPlatformType.androidJvm -> {
                    target.compilations
                        .getByName("main")
                        .defaultSourceSet
                        .dependencies { compileOnly(project.files(jar)) }
                }
            }
        }
    }
}

private fun jvmContracts(
    project: Project,
    name: String,
    symbols: Provider<List<String>>,
    testProfile: String? = null,
): Provider<RegularFile> {
    val output = project.layout.buildDirectory.file("featured/contracts/$name.jar")
    return project.tasks
        .register("generateFeaturedJvm$name", GenerateJvmContracts::class.java) {
            it.symbols.set(symbols)
            it.testPolicy.set(testProfile != null)
            it.testProfile.set(testProfile.orEmpty())
            it.jar.set(output)
        }.flatMap { it.jar }
}

// AGP registers unit tests during project evaluation. Register our callback after AGP's
// even if a convention applies Featured before the Android library plugin.
internal fun Project.afterTestRegistration(action: () -> Unit) {
    pluginManager.withPlugin("com.android.library") { afterEvaluate { action() } }
    afterEvaluate {
        if (!pluginManager.hasPlugin("com.android.library")) action()
    }
}

// A library test is its own final program. Bind the complete graph, including prebuilt implementation
// dependencies, without exporting a test policy, introducing it into main or changing an application profile.
internal fun wireTestPolicies(
    project: Project,
    extension: FeaturedExtension,
) {
    val nativeTests = mutableSetOf<String>()
    val androidTests = mutableMapOf<String, FileCollection>()
    project.pluginManager.withPlugin("com.android.library") {
        androidTestClasses(project) { name, classes -> androidTests[name] = classes }
    }
    project.afterTestRegistration {
        val tests = project.tasks.withType(Test::class.java).names
        if (extension.testProfiles.isNotEmpty()) {
            require(!extension.finalProduct && !project.pluginManager.hasPlugin("application")) {
                "featured.testProfile is only for isolated library tests in ${project.path}. Use featured.profiles for applications"
            }
            val unknown = extension.testProfiles.keys.filterNotNull() - tests - nativeTests
            require(unknown.isEmpty()) { "Unknown Featured test tasks in ${project.path}: $unknown" }
        }
        if (extension.product == null && !project.pluginManager.hasPlugin("com.android.application")) {
            for (name in tests) {
                val classes = project.objects.fileCollection()
                val output = name + "Policy"
                val check = verifyKeys(project, output, classes)
                val symbols = check.flatMap { it.schema }.map { it.asFile.readLines() }
                val bindings = jvmContracts(project, output.replaceFirstChar { it.uppercase() }, symbols, extension.testProfileFor(name))
                project.tasks.named(name, Test::class.java).configure {
                    val host = androidTests[name]
                    if (host == null) classes.from(it.classpath) else classes.from(host, it.testClassesDirs)
                    it.classpath = project.files(bindings, it.classpath)
                }
            }
        }
    }
    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
        kotlin.targets.withType(KotlinNativeTarget::class.java).all { target ->
            target.binaries.withType(TestExecutable::class.java).all { binary ->
                val linkTask = binary.linkTaskProvider.name
                nativeTests += linkTask
                val profile = project.provider { extension.testProfileFor(linkTask) }
                val main = target.compilations.getByName("main")
                val suffix = binary.name.replaceFirstChar { it.uppercase() }
                val output = target.name + suffix + "Policy"
                val check = nativePolicySchema(project, main, output, NativePolicyMode.TEST)
                check.configure { it.klibs.from(binary.compilation.compileDependencyFiles) }
                val symbols = check.flatMap { it.schema }.map { it.asFile.readLines() }
                val folder = project.layout.buildDirectory.dir("featured/$output/bindings")
                val generate =
                    project.tasks.register(
                        "generateFeatured" + output.replaceFirstChar { it.uppercase() },
                        GenerateConfigParamTask::class.java,
                    ) {
                        it.outputDir.set(folder)
                        it.sources.set(
                            symbols.zip(profile) { names, selected ->
                                val modes = testModes(names, selected)
                                if (modes.isEmpty()) {
                                    emptyMap()
                                } else {
                                    mapOf("TestPolicy.kt" to nativeBindings(modes))
                                }
                            },
                        )
                    }
                val tests = policyCompilation(project, main, "featured${suffix}Policy")
                tests.defaultSourceSet.kotlin.srcDir(generate.flatMap { it.outputDir })
                binary.linkTaskProvider.configure { it.libraries.from(tests.output.classesDirs) }
            }
        }
    }
}

internal fun policyCompilation(
    project: Project,
    owner: KotlinNativeCompilation,
    name: String,
): KotlinNativeCompilation {
    val compilation = owner.target.compilations.create(name)
    // Both sides must have the same KLIB identity. Debug builds resolve a dependency by its manifest name.
    compilation.compileTaskProvider.configure { it.compilerOptions.moduleName.set(LINK_PACKAGE) }
    // Compose requires the owner's runtime even for constant functions. Importing the complete
    // classpath here would create a dependency cycle between the binding KLIB and its callers.
    project.pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
        val graph = project.configurations.getByName(owner.compileDependencyConfigurationName)
        val groups = setOf("androidx.compose.runtime", "org.jetbrains.compose.runtime")
        val runtime =
            graph.incoming.artifactView { view ->
                view.componentFilter {
                    it is ModuleComponentIdentifier && it.group in groups
                }
            }
        compilation.compileDependencyFiles += runtime.files
    }
    return compilation
}

@CacheableTask
public abstract class GenerateJvmContracts : DefaultTask() {
    @get:Input public abstract val symbols: ListProperty<String>

    @get:Input public abstract val testPolicy: Property<Boolean>

    @get:Input public abstract val testProfile: Property<String>

    @get:OutputFile public abstract val jar: RegularFileProperty

    @TaskAction
    public fun generate() {
        val input = symbols.get()
        writeBindings(jar.get().asFile, if (testPolicy.get()) testModes(input, testProfile.get()) else input.associateWith { null })
    }
}

private val Mode.baseCode: Int get() =
    when (default) {
        null -> -1
        true -> 1
        false -> 0
    }

internal fun nativeBindings(bindings: Map<String, Mode?>): String =
    buildString {
        appendLine("package $LINK_PACKAGE")
        for ((symbol, mode) in bindings.toSortedMap()) {
            val body = mode?.decision?.code?.toString() ?: "error(\"Missing Featured application profile\")"
            appendLine("public fun $symbol(): Int = $body")
            appendLine("public fun ${symbol}_base(): Int = ${mode?.baseCode ?: -1}")
            appendLine("public fun ${symbol}_remote(): String? = ${mode?.remote?.quoted() ?: "null"}")
            appendLine("public fun ${symbol}_resolver(): String = ${(mode?.resolver ?: Resolver.Standard).name.quoted()}")
        }
    }

internal fun writeBindings(
    file: File,
    bindings: Map<String, Mode?>,
) {
    JarOutputStream(file.outputStream().buffered()).use { jar ->
        for ((symbol, mode) in bindings.toSortedMap()) {
            val decision = mode?.decision
            val name = "${LINK_PACKAGE.replace('.', '/')}/$symbol"
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            // Only the compile-time signatures are source-callable. The implementation is a binary bridge.
            val access = Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or (if (decision != null) Opcodes.ACC_SYNTHETIC else 0)
            writer.visit(Opcodes.V1_8, access, name, null, "java/lang/Object", null)
            val method = writer.visitMethod(access or Opcodes.ACC_STATIC, "decision", "()I", null, null)
            method.visitCode()
            if (decision == null) {
                method.visitTypeInsn(Opcodes.NEW, "java/lang/LinkageError")
                method.visitInsn(Opcodes.DUP)
                method.visitLdcInsn("Missing Featured application policy")
                method.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/LinkageError", "<init>", "(Ljava/lang/String;)V", false)
                method.visitInsn(Opcodes.ATHROW)
            } else {
                method.visitInsn(Opcodes.ICONST_0 + decision.code)
                method.visitInsn(Opcodes.IRETURN)
            }
            method.visitMaxs(0, 0)
            method.visitEnd()

            fun constant(
                id: String,
                value: Any?,
                type: String,
            ) {
                val m = writer.visitMethod(access or Opcodes.ACC_STATIC, id, "()$type", null, null)
                m.visitCode()
                if (value == null) m.visitInsn(Opcodes.ACONST_NULL) else m.visitLdcInsn(value)
                m.visitInsn(if (type == "I") Opcodes.IRETURN else Opcodes.ARETURN)
                m.visitMaxs(0, 0)
                m.visitEnd()
            }
            constant("remote", mode?.remote, "Ljava/lang/String;")
            constant("resolver", (mode?.resolver ?: Resolver.Standard).name, "Ljava/lang/String;")
            constant("base", mode?.baseCode ?: -1, "I")
            writer.visitEnd()
            jar.putNextEntry(JarEntry("$name.class").apply { time = 0 })
            jar.write(writer.toByteArray())
            jar.closeEntry()
        }
    }
}
