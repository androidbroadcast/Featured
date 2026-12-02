plugins {
    application
    kotlin("jvm") version "2.3.21"
    id("dev.androidbroadcast.featured")
}

dependencies {
    implementation(files("../published/build/libs/published-consumer.jar"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-javaprefs-provider")
}

featured {
    generation { packageName = "fixture.regenerated" }
    localFlags { boolean("new_checkout", default = false) }
    remoteFlags { boolean("new_checkout", default = false) }
}

application { mainClass.set("UpgradeKt") }
