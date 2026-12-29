plugins {
    alias(libs.plugins.android.library)
    id("demo.featured-reader")
}
android {
    namespace = "demo.reader"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    api(project(":flags"))
    implementation(project(":rollouts"))
    testImplementation(libs.featured.testing)
    testImplementation("junit:junit:4.13.2")
}
