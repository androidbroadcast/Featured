package dev.androidbroadcast.featured.gradle

import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import com.android.build.api.variant.Variant
import org.gradle.api.Project
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.tasks.TaskProvider

// Keep all AGP types out of the decorated plugin class on JVM-only classpaths.
internal fun wireAndroid(
    target: Project,
    extension: FeaturedExtension,
    contexts: MutableSet<Context>,
    application: Boolean,
    generate: (Context) -> TaskProvider<GenerateConfigParamTask>,
) {
    val components = target.extensions.getByType(AndroidComponentsExtension::class.java)
    // Validate every variant name regardless of when another plugin disables it.
    components.beforeVariants { contexts += Context(it.name, false) }
    components.onVariants { variant ->
        val context = Context(variant.name, false)
        checkNotNull(variant.sources.kotlin).addGeneratedSourceDirectory(generate(context), GenerateConfigParamTask::outputDir)
        if (application) {
            val product = extension.product
            val profile =
                product?.let {
                    requireNotNull(it.android[variant.name]) { "Missing Featured profile for ${target.path}/${variant.name}" }
                }
            val separateQa = profile?.enableInspector != true
            val inspector = profile?.enableInspector == true || (separateQa && variant.name in extension.inspector.variants)
            val overrides = profile?.enableOverrides == true || (separateQa && (inspector || variant.name in extension.storage.variants))
            if (overrides) {
                target.dependencies.add(
                    "${variant.name}Implementation",
                    "dev.androidbroadcast.featured:featured-overrides:$featuredVersion",
                )
            }
            val artifacts =
                variant.runtimeConfiguration.incoming
                    .artifactView { view ->
                        view.attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "android-classes-jar")
                    }.files
            val check = verifyKeys(target, variant.name, artifacts, extension)
            variant.lifecycleTasks.registerPreBuild(check)
            run {
                val policy = applicationPolicy(target, variant.name, profile ?: ProductProfile("default"), check.flatMap { it.schema })
                variant.artifacts
                    .forScope(ScopedArtifacts.Scope.PROJECT)
                    .use(policy)
                    .toAppend(ScopedArtifact.CLASSES, GenerateApplicationPolicy::jar)
            }
            if (inspector) wireInspector(target, variant, extension, check, overrides)
        }
    }
}

private fun wireInspector(
    target: Project,
    variant: Variant,
    extension: FeaturedExtension,
    check: TaskProvider<VerifyFeaturedKeys>,
    allowOverrides: Boolean,
) {
    val name = variant.name
    target.dependencies.add("${name}Implementation", "dev.androidbroadcast.featured:featured-inspector:$featuredVersion")
    val local =
        target.provider {
            extension.groups.filter { it.flags.isNotEmpty() }.map { group ->
                val pkg = group.packageName ?: extension.packageName
                "${pkg.replace('.', '/')}/${group.name}"
            }
        }
    val generator = jvmInspector(target, name, check, allowOverrides)
    generator.configure { it.localGroups.set(local) }
    checkNotNull(variant.sources.kotlin).addGeneratedSourceDirectory(generator, GenerateFeaturedInspector::sources)
    // Keep the generated class out of the runtime graph used to discover its own inputs.
    variant.artifacts
        .forScope(ScopedArtifacts.Scope.PROJECT)
        .use(generator)
        .toAppend(ScopedArtifact.CLASSES, GenerateFeaturedInspector::groupsJar)
    target.dependencies.add("${name}CompileOnly", target.files(generator.flatMap { it.groupsJar }))
}
