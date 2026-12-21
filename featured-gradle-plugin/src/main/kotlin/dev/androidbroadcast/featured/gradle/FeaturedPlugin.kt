package dev.androidbroadcast.featured.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.android.build.api.variant.Variant
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal val featuredVersion: String by lazy {
    checkNotNull(FeaturedPlugin::class.java.getResourceAsStream("/dev/androidbroadcast/featured/version.txt"))
        .bufferedReader().use { it.readText().trim() }
}

public class FeaturedApplicationPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply(FeaturedPlugin::class.java)
    }
}

public class FeaturedPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val extension = target.extensions.create("featured",FeaturedExtension::class.java)
        target.pluginManager.apply(CompilerSupport::class.java)
        val contexts = mutableSetOf<Context>()
        val owner = target.path
        fun generate(context: Context? = null, common: Boolean = false): TaskProvider<GenerateConfigParamTask> {
            val suffix = context?.name?.replaceFirstChar { it.uppercase() }.orEmpty()
            val output = target.layout.buildDirectory.dir("generated/featured/${context?.name ?: "commonMain"}")
            val sources = target.provider { extension.render(owner,context,common) }
            return target.tasks.register("generateConfigParam$suffix",GenerateConfigParamTask::class.java) {
                it.group = "featured"
                it.outputDir.set(output)
                it.sources.set(sources)
            }
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            wireGeneratedSourcesToKotlinJvm(target, generate().flatMap { it.outputDir })
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            wireGeneratedSourcesToKmp(target, generate(common=true).flatMap { it.outputDir })
            val kotlin = target.extensions.getByType(KotlinMultiplatformExtension::class.java)
            kotlin.targets.all { platform ->
                if (platform.platformType != KotlinPlatformType.common) {
                    val context = Context(platform.name,true)
                    contexts += context
                    val task = generate(context)
                    platform.compilations.matching { it.name == "main" }.all { compilation ->
                        compilation.defaultSourceSet.kotlin.srcDir(task.flatMap { it.outputDir })
                    }
                }
            }
        }
        fun android(variant: Variant) {
            val context = Context(variant.name,false)
            contexts += context
            checkNotNull(variant.sources.kotlin).addGeneratedSourceDirectory(generate(context),GenerateConfigParamTask::outputDir)
        }
        target.pluginManager.withPlugin("com.android.library") {
            target.extensions.getByType(LibraryAndroidComponentsExtension::class.java).onVariants { android(it) }
        }
        target.pluginManager.withPlugin("com.android.application") {
            target.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variant ->
                android(variant)
                if (variant.name in extension.storage.variants) {
                    val scope = target.configurations.dependencyScope("featuredOverrides" + variant.name.replaceFirstChar { it.uppercase() })
                    target.dependencies.add(scope.name, "dev.androidbroadcast.featured:featured-overrides:$featuredVersion")
                    variant.compileConfiguration.extendsFrom(scope.get())
                    variant.runtimeConfiguration.extendsFrom(scope.get())
                }
                verifyKeys(target,variant,extension)
            }
        }
        target.afterEvaluate {
            extension.validate(owner,contexts,target.pluginManager.hasPlugin("com.android.application"))
        }
    }
}
