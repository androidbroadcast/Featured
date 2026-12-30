package dev.androidbroadcast.featured.apicompat

import org.jetbrains.kotlin.buildtools.api.ExperimentalBuildToolsApi
import org.jetbrains.kotlin.buildtools.api.KotlinToolchains
import org.jetbrains.kotlin.buildtools.api.abi.AbiValidationToolchain.Companion.abiValidation
import org.jetbrains.kotlin.buildtools.api.abi.KlibTargetId
import org.jetbrains.kotlin.buildtools.api.abi.KlibTargetType
import org.jetbrains.kotlin.buildtools.api.abi.dumpKlibAbiToStringOperation
import java.io.File
import java.util.Properties

/** Extra release review of the public Kotlin surface. The Android gate keeps its own inputs and policy. */
@OptIn(ExperimentalBuildToolsApi::class)
internal object PublishedApi {
    private val libraries = listOf("core", "compose", "inspector", "overrides", "testing")
    private val nativeTargets =
        mapOf(
            KlibTargetId(KlibTargetType.IOS_ARM64, "iosArm64") to "iosarm64",
            KlibTargetId(KlibTargetType.IOS_SIMULATOR_ARM64, "iosSimulatorArm64") to "iossimulatorarm64",
        )

    @JvmStatic
    public fun main(args: Array<String>) {
        val (mode, root, repo, output) = args
        require(repo.isNotBlank() && File(repo).isAbsolute) { "Pass -PfeaturedApiRepo=<absolute staged repository path>" }
        val properties = Properties()
        File(root, "gradle.properties").inputStream().use(properties::load)
        val version = properties.getProperty("VERSION_NAME")
        val tools = System.getProperty("android.api.compat.tools").split(File.pathSeparator).map { File(it).toPath() }
        val baseline = File(root, "api/published")
        val directory = File(output).apply { mkdirs() }
        val dumps = mutableMapOf<String, String>()

        fun staged(
            artifact: String,
            extension: String,
        ) = File(repo, "dev/androidbroadcast/featured/$artifact/$version/$artifact-$version.$extension")
            .also { require(it.isFile) { "Missing publication: $it" } }
            .toPath()

        for (name in libraries.map { "$it-jvm" } + listOf("testing-junit4", "gradle-plugin")) {
            val module = "featured-$name"
            dumps[module] = JvmAbiDumper.dump(listOf(staged(module, "jar")), tools)
        }
        KotlinToolchains.loadImplementation(tools).createBuildSession().use { session ->
            for (name in libraries) {
                val klibs = nativeTargets.mapValues { (_, target) -> staged("featured-$name-$target", "klib") }
                val result = StringBuilder()
                val operation = session.kotlinToolchains.abiValidation.dumpKlibAbiToStringOperation(result, klibs)
                session.executeOperation(operation)
                dumps["featured-$name-ios"] = result.toString()
            }
        }
        val changes = comparePublishedApi(baseline, directory, dumps)
        println("Read ${dumps.size} ABI dumps for $version into $directory")
        if (mode == "check") {
            check(changes.isEmpty()) { "Review published API changes in $changes. Compare $baseline with $directory." }
        }
    }
}

/** A comparison writes only the inspection directory. A baseline change needs a separate review. */
internal fun comparePublishedApi(
    baseline: File,
    directory: File,
    dumps: Map<String, String>,
): Set<String> {
    check(dumps.isNotEmpty()) { "No published artifacts" }
    val changes = mutableSetOf<String>()
    for ((name, text) in dumps) {
        check(text.isNotBlank()) { "Empty ABI for $name" }
        val file = "$name.api"
        val dump = text.replace("\r\n", "\n").trimEnd() + "\n"
        directory.resolve(file).writeText(dump)
        val expected = baseline.resolve(file)
        if (!expected.isFile || expected.readText() != dump) changes.add(file)
    }
    for (expected in baseline.listFiles().orEmpty()) {
        if (expected.extension == "api" && expected.nameWithoutExtension !in dumps) changes.add(expected.name)
    }
    return changes
}
