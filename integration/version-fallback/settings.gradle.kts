pluginManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version providers.gradleProperty("kotlinVersion").getOrElse("2.4.20")
    }
}
dependencyResolutionManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral()
    }
}
rootProject.name = "FeaturedFallback"
