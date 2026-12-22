pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        val candidate = providers.gradleProperty("candidateRepo").orNull
        if (candidate != null) {
            exclusiveContent {
                forRepository { maven { url = uri(candidate) } }
                filter { includeGroup("dev.androidbroadcast.featured") }
            }
        }
        google { content { excludeGroup("dev.androidbroadcast.featured") } }
        mavenCentral()
    }
}

rootProject.name = "FeaturedRegressionCheck"
