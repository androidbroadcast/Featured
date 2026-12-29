plugins { `java-library` }
repositories {
    mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    mavenCentral { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
    gradlePluginPortal { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }
}
dependencies {
    implementation("dev.androidbroadcast.featured:dev.androidbroadcast.featured.gradle.plugin:2.0.0-alpha04-SNAPSHOT")
    implementation(
        "dev.androidbroadcast.featured.application:dev.androidbroadcast.featured.application.gradle.plugin:2.0.0-alpha04-SNAPSHOT",
    )
    implementation("com.android.tools.build:gradle:9.2.1")
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
}
