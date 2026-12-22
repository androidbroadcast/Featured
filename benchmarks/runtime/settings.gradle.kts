pluginManagement {
    repositories {
        google { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
        mavenCentral()
        gradlePluginPortal { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
    }
    plugins {
        id("dev.androidbroadcast.featured") version providers.gradleProperty("featuredVersion").get()
    }
}

dependencyResolutionManagement {
    repositories {
        google { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
        mavenCentral()
    }
}

rootProject.name = "FeaturedRuntimeBench"
include(":model", ":app")
