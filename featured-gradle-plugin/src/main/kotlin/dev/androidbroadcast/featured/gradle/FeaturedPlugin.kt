package dev.androidbroadcast.featured.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal val featuredVersion: String by lazy {
    checkNotNull(FeaturedPlugin::class.java.getResourceAsStream("/dev/androidbroadcast/featured/version.txt"))
        .bufferedReader()
        .use { it.readText().trim() }
}

public class FeaturedApplicationPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply(FeaturedPlugin::class.java)
        target.registerPolicyComparison()
        target.extensions.getByType(FeaturedExtension::class.java).finalProduct = true
        target.afterEvaluate {
            val extension = target.extensions.getByType(FeaturedExtension::class.java)
            // A KMP library may leave symbols open. A final application must close its entire graph.
            if (extension.product == null) verifyUnboundNativeOutputs(target)
            if (extension.product?.desktop.isNullOrEmpty()) verifyUnboundDesktopOutputs(target, extension)
        }
    }
}

public class FeaturedPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val extension = target.extensions.create("featured", FeaturedExtension::class.java)
        extension.configureContracts = { wirePolicyContracts(target, extension) }
        wireTestPolicies(target, extension)
        val outputs = mutableSetOf<Pair<String, String>>()
        var desktop = false
        extension.configureProduct = { product ->
            if (product.desktop.isNotEmpty()) wireDesktopPolicies(target, extension, product) { desktop = true }
            wireNativePolicies(target, product, outputs)
        }
        extension.inspector.configureDesktop = { wireDesktopInspector(target, it) }
        extension.inspector.configureIos = { wireIosInspector(target) }
        target.pluginManager.apply(CompilerSupport::class.java)
        val contexts = mutableSetOf<Context>()
        val owner = target.path

        fun generate(
            context: Context? = null,
            common: Boolean = false,
            native: Boolean = false,
        ): TaskProvider<GenerateConfigParamTask> {
            val suffix = context?.name?.replaceFirstChar { it.uppercase() }.orEmpty()
            val output = target.layout.buildDirectory.dir("generated/featured/${context?.name ?: "commonMain"}")
            val sources = target.provider { extension.render(owner, context, common, native) }
            return target.tasks.register("generateConfigParam$suffix", GenerateConfigParamTask::class.java) {
                it.group = "featured"
                it.outputDir.set(output)
                it.sources.set(sources)
            }
        }
        target.pluginManager.withPlugin("application") {
            val check = verifyKeys(target, "jvm", target.configurations.getByName("runtimeClasspath"), extension)
            target.tasks.matching { it.name == "jar" || it.name == "run" }.configureEach { it.dependsOn(check) }
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            wireGeneratedSourcesToKotlinJvm(target, generate().flatMap { it.outputDir })
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            wireGeneratedSourcesToKmp(target, generate(common = true).flatMap { it.outputDir })
            val kotlin = target.extensions.getByType(KotlinMultiplatformExtension::class.java)
            kotlin.targets.all { platform ->
                if (platform.platformType != KotlinPlatformType.common) {
                    val context = Context(platform.name, true)
                    contexts += context
                    val task = generate(context, native = platform.platformType == KotlinPlatformType.native)
                    platform.compilations.matching { it.name == "main" }.all { compilation ->
                        compilation.defaultSourceSet.kotlin.srcDir(task.flatMap { it.outputDir })
                    }
                }
            }
        }
        target.pluginManager.withPlugin("com.android.library") {
            wireAndroid(target, extension, contexts, false) { generate(it) }
        }
        target.pluginManager.withPlugin("com.android.application") {
            extension.finalProduct = true
            wireAndroid(target, extension, contexts, true) { generate(it) }
        }
        target.afterEvaluate {
            val android = target.pluginManager.hasPlugin("com.android.application")
            extension.validate(owner, contexts, android)
            extension.product?.let {
                val variants =
                    if (android) {
                        contexts
                            .filterNot { context ->
                                context.kmp
                            }.map { context -> context.name }
                            .toSet()
                    } else {
                        emptySet()
                    }
                it.validate(variants, outputs, desktop)
            }
        }
    }
}
