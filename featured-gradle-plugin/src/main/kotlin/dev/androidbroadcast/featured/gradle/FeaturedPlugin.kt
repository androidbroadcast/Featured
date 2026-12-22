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
    }
}

public class FeaturedPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val extension = target.extensions.create("featured", FeaturedExtension::class.java)
        target.pluginManager.apply(CompilerSupport::class.java)
        val contexts = mutableSetOf<Context>()
        val owner = target.path

        fun generate(
            context: Context? = null,
            common: Boolean = false,
        ): TaskProvider<GenerateConfigParamTask> {
            val suffix = context?.name?.replaceFirstChar { it.uppercase() }.orEmpty()
            val output = target.layout.buildDirectory.dir("generated/featured/${context?.name ?: "commonMain"}")
            val sources = target.provider { extension.render(owner, context, common) }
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
                    val task = generate(context)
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
            wireAndroid(target, extension, contexts, true) { generate(it) }
        }
        target.afterEvaluate {
            extension.validate(owner, contexts, target.pluginManager.hasPlugin("com.android.application"))
        }
    }
}
