dependencyResolutionManagement {
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
    repositories {
        exclusiveContent {
            forRepository {
                if (providers.systemProperty("maven.repo.local").isPresent) mavenLocal() else mavenCentral()
            }
            filter { includeGroupAndSubgroups("dev.androidbroadcast.featured") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "consumer-conventions"
