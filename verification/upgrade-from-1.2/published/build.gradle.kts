plugins {
    application
    kotlin("jvm") version "2.3.21"
    id("dev.androidbroadcast.featured") version "1.2.0"
}
dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:1.2.0"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-javaprefs-provider")
}
featured {
    localFlags {
        boolean("new_checkout", default = false)
        boolean("legacy_local", default = false)
    }
    remoteFlags { boolean("legacy_remote", default = false) }
}

tasks.jar { archiveFileName.set("published-consumer.jar") }

kotlin.sourceSets.named("main") { kotlin.srcDir(tasks.named("generateConfigParam").map { it.outputs.files.singleFile }) }

application { mainClass.set("PublishedKt") }
