plugins {
    id("dev.androidbroadcast.featured")
    id("com.android.library")
}
android {
    namespace = "qa.reader"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}
dependencies {
    implementation(project(":bridge"))
    testImplementation(project(":test-catalog"))
    testImplementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha04-SNAPSHOT")
    testImplementation("junit:junit:4.13.2")
}
featured {
    testProfile("locked")
    testProfile("development", task = "testDebugUnitTest")
}
