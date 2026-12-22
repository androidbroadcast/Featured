pluginManagement {
    repositories {
        google { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
        mavenCentral()
        gradlePluginPortal { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
    }
    plugins {
        id("dev.androidbroadcast.featured") version "2.0.0-alpha01"
        id("dev.androidbroadcast.featured.application") version "2.0.0-alpha01"
    }
}

dependencyResolutionManagement {
    repositories {
        google { content { excludeGroupByRegex("dev[.]androidbroadcast[.]featured.*") } }
        mavenCentral()
    }
}
buildCache {
    local {
        directory = rootDir.resolve(".task-cache")
    }
}
rootProject.name = "Checkout"
include(":app")
repeat(49) { include(":feature$it") }
