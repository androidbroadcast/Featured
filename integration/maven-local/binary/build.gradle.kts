import dev.androidbroadcast.featured.gradle.FeaturedVisibility

plugins {
    id("com.android.library")
    id("dev.androidbroadcast.featured")
    `maven-publish`
}
android {
    namespace = "qa.binary"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
    publishing { singleVariant("release") }
}
dependencies { api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT") }
featured {
    packageName = "qa.binary"
    visibility = FeaturedVisibility.PUBLIC
    flags("BinaryFlags") {
        "experiment"(key = "binary.experiment", default = false)
        "banner"(key = "binary.banner", default = false) { forceFor("release", true) }
        "low"(key = "binary.int", default = 1) { forceFor("release", Int.MIN_VALUE) }
        "delay"(key = "binary.long", default = 1L) { forceFor("release", Long.MIN_VALUE) }
        "rate"(key = "binary.double", default = 1.0) { forceFor("release", -0.0) }
        "message"(key = "binary.text", default = "empty") { forceFor("release", "К оплате\n\"5\$\"") }
    }
}
afterEvaluate {
    publishing.publications.create<MavenPublication>("binary") {
        from(components["release"])
        groupId = "local.featured.qa"
        artifactId = "binary"
        version = "1.0"
    }
}
