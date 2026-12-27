package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import java.io.File
import javax.inject.Inject

internal fun applicationPolicy(
    project: Project,
    output: String,
    profile: ProductProfile,
    schema: Provider<RegularFile>,
    native: Boolean = false,
): TaskProvider<GenerateApplicationPolicy> {
    val directory = project.layout.buildDirectory.dir("featured/$output")
    val owner = project.path
    val policy = profile.decisions.entries.associate { it.key.name to it.value.name }
    val rules = project.layout.projectDirectory.file("src/featured/${profile.name}/Rules.kt")
    val compiler =
        if (rules.asFile.isFile) {
            project.configurations.detachedConfiguration(
                project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:${project.getKotlinPluginVersion()}"),
            )
        } else {
            null
        }
    val suffix = output.replaceFirstChar { it.uppercase() }
    val task =
        project.tasks.register("generateFeaturedPolicy$suffix", GenerateApplicationPolicy::class.java) {
            it.group = "featured"
            it.product.set(owner)
            it.outputName.set(output)
            it.profileName.set(profile.name)
            it.decisions.set(policy)
            it.schema.set(schema)
            it.report.set(directory.map { dir -> dir.file("policy.txt") })
            it.api.set(directory.map { dir -> dir.dir("rules-api") })
            if (compiler != null) {
                it.rules.set(rules)
                it.compiler.from(compiler)
            }
            if (native) {
                it.sources.set(directory.map { dir -> dir.dir("bindings") })
            } else {
                it.jar.set(directory.map { dir -> dir.file("bindings.jar") })
            }
        }
    if (compiler != null) {
        val model = profile.rulesModel ?: FeaturedRulesModel(project, profile.name).also { profile.rulesModel = it }
        model.add(schema, task)
    }
    return task
}

internal fun resolveProduct(
    rows: List<FlagSchema>,
    policy: Map<FlagCategory, Decision>,
    replacements: Map<String, Decision>,
    context: String,
): Map<FlagSchema, Decision> {
    val fields = rows.filter { it.type == "Boolean" }.sortedBy { it.path }
    val unique = mutableSetOf<String>()
    val resolved =
        fields.associateWith { field ->
            require(unique.add(field.path)) { "Duplicate flag path ${field.path} in $context" }
            val category = requireNotNull(field.category) { "Missing category for ${field.path} in $context" }
            val decision = requireNotNull(policy[category]) { "Missing $category policy for ${field.path} in $context" }
            replacements[field.path] ?: decision
        }
    require(unique.containsAll(replacements.keys)) { "Unknown flag in $context: ${replacements.keys - unique}" }
    return resolved
}

@CacheableTask
public abstract class GenerateApplicationPolicy
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:Input public abstract val product: Property<String>

        @get:Input public abstract val outputName: Property<String>

        @get:Input public abstract val profileName: Property<String>

        @get:Input public abstract val decisions: MapProperty<String, String>

        @get:InputFile
        @get:PathSensitive(PathSensitivity.NONE)
        public abstract val schema: RegularFileProperty

        @get:Optional
        @get:InputFile
        @get:PathSensitive(PathSensitivity.NAME_ONLY)
        public abstract val rules: RegularFileProperty

        @get:Classpath public abstract val compiler: ConfigurableFileCollection

        @get:OutputDirectory public abstract val api: DirectoryProperty

        @get:OutputFile public abstract val report: RegularFileProperty

        @get:Optional
        @get:OutputFile
        public abstract val jar: RegularFileProperty

        @get:Optional
        @get:OutputDirectory
        public abstract val sources: DirectoryProperty

        @TaskAction
        public fun generate() {
            val context = "${product.get()} / ${outputName.get()} / ${profileName.get()}"
            val rows =
                schema
                    .get()
                    .asFile
                    .readLines()
                    .map(FlagSchema::read)
            val policy = decisions.get().entries.associate { FlagCategory.valueOf(it.key) to Decision.valueOf(it.value) }
            val defaults = resolveProduct(rows, policy, emptyMap(), context)
            val file = api.get().file("RulesApi.kt").asFile
            file.writeText(productRulesApi(defaults.keys.map { it.path }, rules.isPresent))
            val exceptions = if (rules.isPresent) executeRules(file, context) else emptyMap()
            val resolved = resolveProduct(rows, policy, exceptions, context)
            val bindings = resolved.entries.associate { it.key.symbol to it.value }
            if (jar.isPresent) writeBindings(jar.get().asFile, bindings)
            if (sources.isPresent) {
                sources
                    .get()
                    .file("ApplicationPolicy.kt")
                    .asFile
                    .writeText(nativeBindings(bindings))
            }
            report.get().asFile.writeText(
                buildString {
                    appendLine(context)
                    for ((field, decision) in resolved) {
                        val origin = if (field.path in exceptions) "replace" else field.category?.name
                        appendLine("${field.path} [${field.key}] $decision ($origin) ${field.symbol}")
                    }
                },
            )
        }

        private fun executeRules(
            api: File,
            context: String,
        ): Map<String, Decision> {
            val jar = temporaryDir.resolve("rules.jar")
            val results = temporaryDir.resolve("resolved.txt")
            val stdlib = compiler.filter { it.name.startsWith("kotlin-stdlib-") }
            val source = rules.get().asFile
            try {
                exec.javaexec {
                    it.classpath(compiler)
                    it.mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
                    it.args("-no-stdlib", "-no-reflect", "-classpath", stdlib.asPath, "-d", jar, api, source)
                }
                exec.javaexec {
                    it.classpath(jar, stdlib)
                    it.mainClass.set("featured.rules.RulesApiKt")
                    it.args(results)
                }
            } catch (failure: Exception) {
                throw IllegalArgumentException("Invalid Featured rules in $source for $context", failure)
            }
            return results.readLines().associate { it.substringBefore('=') to Decision.valueOf(it.substringAfter('=')) }
        }
    }
