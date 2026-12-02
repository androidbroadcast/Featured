pluginManagement {
    includeBuild("../../../featured-gradle-plugin")
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}
rootProject.name = "upgrade-consumer"
includeBuild("../../..") {
    dependencySubstitution {
        substitute(module("dev.androidbroadcast.featured:featured-core")).using(project(":core"))
        substitute(module("dev.androidbroadcast.featured:featured-javaprefs-provider")).using(project(":providers:javaprefs"))
    }
}
