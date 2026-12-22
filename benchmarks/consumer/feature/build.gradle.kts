plugins {
    `java-library`
    alias(libs.plugins.kotlinJvm)
    id("dev.androidbroadcast.featured")
}

kotlin {
    jvmToolchain(17)
}

val index = name.removePrefix("feature").toInt()
dependencies {
    if (index >= 10) {
        api(project(":feature${index % 10}"))
        api(project(":feature${(index + 1) % 10}"))
    }
    api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
}

featured {
    packageName = "bench.f$index"
    compilerPlugin { enabled = providers.gradleProperty("useIr").get().toBoolean() }
    val count = providers.gradleProperty("flags").get().toInt()
    flags("LibraryFlags") {
        for (i in index until count - 4 step 49) {
            val name = if (i == 0) "rule.0" else "rule.$i"
            "rule$i"(key = name, default = i + 1) { remoteKey(name) }
        }
    }
}
