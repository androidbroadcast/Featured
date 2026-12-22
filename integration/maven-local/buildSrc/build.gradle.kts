plugins { `java-library` }
repositories {
    mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    google()
    mavenCentral()
    gradlePluginPortal()
}
dependencies {
    implementation("dev.androidbroadcast.featured:dev.androidbroadcast.featured.gradle.plugin:2.0.0-alpha01")
    implementation("dev.androidbroadcast.featured.application:dev.androidbroadcast.featured.application.gradle.plugin:2.0.0-alpha01")
    implementation("com.android.tools.build:gradle:9.2.1")
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
}
