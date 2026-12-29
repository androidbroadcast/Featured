package dev.androidbroadcast.featured.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test

/**
 * Optional check for shared build logic. A dependency alone cannot register tasks on its consumer.
 * Check only final Android variants and isolated JVM tests that lack Featured's normal wiring.
 */
public class FeaturedBindingCheckPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.withPlugin("com.android.application") { checkAndroidBindings(target) }
        target.afterTestRegistration {
            if (target.plugins.hasPlugin(FeaturedPlugin::class.java) || target.pluginManager.hasPlugin("com.android.application")) {
                return@afterTestRegistration
            }
            for (name in target.tasks.withType(Test::class.java).names) {
                val test = target.tasks.named(name, Test::class.java)
                val runtime = target.files(target.provider { test.get().classpath })
                val classes = target.files(target.provider { test.get().testClassesDirs }).asFileTree
                val check = checkMissingBindings(target, name, runtime, application = false)
                // A library with no test sources can leave its contracts open for the final app.
                check.configure {
                    it.dependsOn(classes)
                    it.onlyIf("the suite has compiled tests") { !classes.isEmpty }
                }
                test.configure { it.dependsOn(check) }
            }
        }
    }
}

internal fun checkMissingBindings(
    project: Project,
    output: String,
    artifacts: FileCollection,
    application: Boolean,
): TaskProvider<IndexFeaturedClasspath> {
    val suffix = output.replaceFirstChar { it.uppercase() }
    val context = "${project.path} / $output"
    val index = project.layout.buildDirectory.file("featured/$output/unbound.bin")
    return project.tasks.register("checkFeaturedBindings$suffix", IndexFeaturedClasspath::class.java) {
        it.classpath.from(artifacts)
        it.application.set(application)
        it.unboundOutput.set(context)
        it.index.set(index)
    }
}
