plugins {
    id("com.android.library")
    id("dev.androidbroadcast.featured")
}
android {
    namespace = "qa.library"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies { api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha04-SNAPSHOT") }
apply(from = "featured.gradle.kts")
