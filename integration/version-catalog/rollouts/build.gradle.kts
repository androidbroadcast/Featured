plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.featured.library)
}
android {
    namespace = "demo.rollouts"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    implementation(platform(libs.featured.bom))
    implementation(libs.featured.core)
}
featured {
    packageName = "demo.rollouts"
    flags("OptionalFlags") { "badge"("demo.badge", false) }
    config {
        "demo.rollout" { remote("demo_rollout") }
    }
}
