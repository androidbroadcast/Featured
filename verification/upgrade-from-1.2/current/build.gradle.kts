plugins {
    application
    kotlin("jvm") version "2.3.21"
    id("dev.androidbroadcast.featured")
}

dependencies {
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-javaprefs-provider")
}

featured {
    localFlags { boolean("new_checkout", default = false) }
    remoteFlags { boolean("new_checkout", default = false) }
}

application { mainClass.set("UpgradeKt") }
