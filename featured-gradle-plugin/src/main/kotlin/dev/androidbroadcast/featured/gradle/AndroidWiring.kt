package dev.androidbroadcast.featured.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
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
    fun android(variant: Variant) {
        val context = Context(variant.name, false)
        contexts += context
        checkNotNull(variant.sources.kotlin).addGeneratedSourceDirectory(generate(context), GenerateConfigParamTask::outputDir)
    }
    if (!application) {
        target.extensions.getByType(LibraryAndroidComponentsExtension::class.java).onVariants { android(it) }
    } else {
        target.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variant ->
            android(variant)
            if (variant.name in extension.storage.variants) {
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
            variant.lifecycleTasks.registerPreBuild(verifyKeys(target, variant.name, artifacts, extension))
        }
    }
}
