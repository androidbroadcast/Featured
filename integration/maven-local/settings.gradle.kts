pluginManagement {
    repositories {
        mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        gradlePluginPortal { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
    plugins {
        val kotlinVersion = providers.gradleProperty("kotlinVersion").getOrElse("2.4.21")
        id("org.jetbrains.kotlin.jvm") version kotlinVersion
        id("org.jetbrains.kotlin.multiplatform") version kotlinVersion
        id("org.jetbrains.kotlin.plugin.compose") version kotlinVersion
        id("com.android.application") version "9.2.1"
        id("com.android.library") version "9.2.1"
        id("com.android.kotlin.multiplatform.library") version "9.2.1"
        id("dev.androidbroadcast.featured") version "2.0.0-alpha04-SNAPSHOT"
        id("dev.androidbroadcast.featured.application") version "2.0.0-alpha04-SNAPSHOT"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal {
            content {
                includeGroupAndSubgroups("dev.androidbroadcast.featured")
                includeGroup("local.featured.qa")
            }
        }
        google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
        mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    }
}
rootProject.name = "FeaturedConsumer"
include(":app", ":library", ":bridge", ":binary", ":shared", ":client", ":hidden")
include(":reader", ":test-catalog")
