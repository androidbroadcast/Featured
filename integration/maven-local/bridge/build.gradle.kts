plugins {
    id("com.android.library")
    id("dev.androidbroadcast.featured")
}
android {
    namespace = "qa.bridge"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    implementation(project(":hidden"))
    api(project(":library"))
    api("local.featured.qa:binary:1.0")
}
featured {
    packageName = "qa.bridge"
    flags("BridgeFlags") { "badge"(key = "bridge.badge", default = false) }
}
