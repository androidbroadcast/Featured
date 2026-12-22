package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

internal class CompilerSupport : KotlinCompilerPluginSupportPlugin {
    override fun apply(target: Project) = Unit

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean {
        val project = kotlinCompilation.target.project
        if (!project.extensions
                .getByType(FeaturedExtension::class.java)
                .compiler.enabled
        ) {
            return false
        }
        if (kotlinCompilation.target.platformType == KotlinPlatformType.common) return false
        val version = project.getKotlinPluginVersion()
        if (version != "2.4.21") {
            project.logger.warn("Featured IR disabled for Kotlin $version (tested with 2.4.21). Generated readers still work.")
            return false
        }
        return true
    }

    override fun getCompilerPluginId(): String = "dev.androidbroadcast.featured.compiler"

    override fun getPluginArtifact(): SubpluginArtifact =
        SubpluginArtifact("dev.androidbroadcast.featured", "featured-compiler-plugin", featuredVersion)

    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> =
        kotlinCompilation.target.project.provider { emptyList() }
}
