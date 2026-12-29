pluginManagement {
    includeBuild("build-logic")
    repositories {
        exclusiveContent {
            forRepository {
                if (providers.systemProperty("maven.repo.local").isPresent) mavenLocal() else mavenCentral()
            }
            filter { includeGroupAndSubgroups("dev.androidbroadcast.featured") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                if (providers.systemProperty("maven.repo.local").isPresent) mavenLocal() else mavenCentral()
            }
            filter { includeGroupAndSubgroups("dev.androidbroadcast.featured") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "SingleFeaturedVersion"
include(":app", ":reader", ":flags", ":rollouts")
