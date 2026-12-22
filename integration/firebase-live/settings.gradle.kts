pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(providers.gradleProperty("candidateRepo").get()) } }
            filter { includeGroup("dev.androidbroadcast.featured") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "FirebaseLive"
