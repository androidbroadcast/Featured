package sample

import dev.androidbroadcast.featured.gradle.FeaturedExtension
import dev.androidbroadcast.featured.gradle.FlagCategory
import org.gradle.api.Plugin
import org.gradle.api.Project

/** The launchers share a product policy. Libraries only declare flags and their categories. */
class CheckoutPolicies : Plugin<Project> {
    override fun apply(project: Project) {
        val launcher = project.name
        project.extensions.getByType(FeaturedExtension::class.java).policies {
            val debug =
                profile("debug") {
                    policy(FlagCategory.Experimental) { dynamic() }
                    policy(FlagCategory.Rollout) { dynamic() }
                    overrides()
                    inspector()
                }
            val release =
                profile("release") {
                    policy(FlagCategory.Experimental) { force(false) }
                    policy(FlagCategory.Rollout) { dynamic() }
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
