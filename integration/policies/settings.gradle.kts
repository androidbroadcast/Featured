pluginManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("dev.androidbroadcast.featured") version providers.gradleProperty("VERSION_NAME").get()
        id("dev.androidbroadcast.featured.application") version providers.gradleProperty("VERSION_NAME").get()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        google()
        mavenCentral()
    }
}
