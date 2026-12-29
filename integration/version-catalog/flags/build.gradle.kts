import dev.androidbroadcast.featured.gradle.FeaturedVisibility

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.featured.library)
}
android {
    namespace = "demo.flags"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    api(platform(libs.featured.bom))
    api(libs.featured.core)
}
featured {
    packageName = "demo.flags"
    visibility = FeaturedVisibility.PUBLIC
    requireConfigByDefault()
    flags("DemoFlags") {
        "banner"(key = "demo.banner", default = false)
        "rollout"(key = "demo.rollout", default = false)
    }
    config {
        "demo.banner" {
            local()
            profile("production") { force(false) }
        }
    }
}
