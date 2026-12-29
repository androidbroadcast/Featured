import dev.androidbroadcast.featured.gradle.FlagMode

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.featured.application)
}
android {
    namespace = "demo.app"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    implementation(project(":reader"))
    implementation(platform(libs.featured.bom))
    implementation(libs.featured.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
featured {
    profiles {
        android("debug", profile("development") { overrideEditor() })
        val production =
            profile("production") {
                allowModes("demo.banner", FlagMode.FORCED_OFF)
                allowModes("demo.rollout", FlagMode.REMOTE)
            }
        android("release", production)
    }
}
