pluginManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        gradlePluginPortal { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
    plugins {
        id("com.android.application") version providers.gradleProperty("agpVersion").getOrElse("9.2.1")
        id("org.jetbrains.kotlin.android") version providers.gradleProperty("kotlinVersion").getOrElse("2.4.21")
        id("dev.androidbroadcast.featured.application") version "2.0.0-alpha04-SNAPSHOT"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
}

rootProject.name = "Checkout"
