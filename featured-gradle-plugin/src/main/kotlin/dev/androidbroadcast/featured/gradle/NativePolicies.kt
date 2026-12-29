package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeCompilation
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

/** The producer KLIB never changes. Each framework links its own non-exported implementation KLIB. */
internal fun wireNativePolicies(
    project: Project,
    product: ProductPolicies,
    outputs: MutableSet<Pair<String, String>>,
) {
    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
        kotlin.targets.withType(KotlinNativeTarget::class.java).all { target ->
            if (target.konanTarget.family != Family.IOS) return@all
            target.binaries.withType(Framework::class.java).all { framework ->
                val key = target.name to framework.name
                outputs += key
                val profile = requireNotNull(product.ios[key]) { "Missing Featured profile for ${project.path}/$key" }
                val binary = framework.name.replaceFirstChar { it.uppercase() }
                val output = target.name + binary
                if (profile.enableInspector || profile.enableOverrides) {
                    val main = framework.compilation
                    framework.compilation =
                        createIosDebug(
                            project,
                            main,
                            "featured${binary}Qa",
                            profile.enableInspector,
                            profile.enableOverrides,
                            framework,
                            profile,
                        )
                    framework.export(main.output.classesDirs)
                }
                val check = nativePolicySchema(project, framework.compilation, output, NativePolicyMode.APPLICATION)
                val policy = applicationPolicy(project, output, profile, check.flatMap { it.schema }, native = true)
                val binding = policyCompilation(project, framework.compilation, "featured${binary}Policy")
                binding.defaultSourceSet.kotlin.srcDir(policy.flatMap { it.sources })
                framework.linkTaskProvider.configure { it.libraries.from(binding.output.classesDirs) }
            }
        }
    }
}

internal fun verifyUnboundNativeOutputs(project: Project) {
    val kotlin = project.extensions.findByType(KotlinMultiplatformExtension::class.java) ?: return
    kotlin.targets.withType(KotlinNativeTarget::class.java).filter { it.konanTarget.family == Family.IOS }.forEach { target ->
        target.binaries.withType(Framework::class.java).forEach { framework ->
            val output = target.name + framework.name.replaceFirstChar { it.uppercase() }
            val check = nativePolicySchema(project, framework.compilation, output, NativePolicyMode.UNBOUND)
            framework.linkTaskProvider.configure { it.dependsOn(check) }
        }
    }
}

internal enum class NativePolicyMode { APPLICATION, UNBOUND, TEST }

internal fun nativePolicySchema(
    project: Project,
    root: KotlinNativeCompilation,
    output: String,
    mode: NativePolicyMode,
): TaskProvider<CollectNativePolicies> {
    val libraries = project.files(root.compileDependencyFiles, root.output.classesDirs)
    val compiler =
        project.configurations.detachedConfiguration(
            project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:${project.getKotlinPluginVersion()}"),
        )
    val schema = project.layout.buildDirectory.file("featured/$output/schema.txt")
    val suffix = output.replaceFirstChar { it.uppercase() }
    return project.tasks.register("collectFeaturedSchema$suffix", CollectNativePolicies::class.java) {
        it.group = "featured"
        it.klibs.from(libraries)
        it.readerClasspath.from(compiler)
        it.mode.set(mode.name)
        it.schema.set(schema)
    }
}
