pluginManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        gradlePluginPortal { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version providers.gradleProperty("kotlinVersion").getOrElse("2.4.20")
    }
}
dependencyResolutionManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
}
rootProject.name = "FeaturedFallback"
