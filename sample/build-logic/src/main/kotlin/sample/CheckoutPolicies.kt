package sample

import dev.androidbroadcast.featured.gradle.FeaturedExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/** Each output selects a profile. Features own the configuration. */
class CheckoutPolicies : Plugin<Project> {
    override fun apply(project: Project) {
        val launcher = project.name
        project.extensions.getByType(FeaturedExtension::class.java).profiles {
            val debug =
                profile("debug") {
                    overrides()
                    inspector()
                }
            val release =
                profile("release") {
                }
            when (launcher) {
                "android-app" -> {
                    android("debug", debug)
                    android("release", release)
                }

                "desktop" -> {
                    desktop("local", debug)
                    desktop("distribution", release)
                }

                "ios-app" -> {
                    for (target in listOf("iosArm64", "iosSimulatorArm64")) {
                        ios(target, "debugFramework", debug)
                        ios(target, "releaseFramework", release)
                    }
                }

                else -> {
                    error("Unknown sample launcher $launcher")
                }
            }
        }
    }
}
