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
dependencies { api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01") }
featured {
    packageName = "qa.binary"
    visibility = FeaturedVisibility.PUBLIC
    flags("BinaryFlags") {
        "banner"(key = "binary.banner", default = false) { forceFor("release", true) }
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
