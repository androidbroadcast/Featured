import org.gradle.plugins.signing.Sign

// CI checks the non-SNAPSHOT coordinates without exposing release keys to consumer tests.
// Validate the original request once, before Gradle configures the included plugin build.
if (gradle.parent == null) {
    val requested = gradle.startParameter.taskNames
    require(
        !System.getProperty("maven.repo.local").isNullOrBlank() &&
            requested.isNotEmpty() &&
            requested.all { it.substringAfterLast(':') == "publishToMavenLocal" },
    ) { "This init script requires only publishToMavenLocal tasks and an explicit -Dmaven.repo.local" }
}

allprojects {
    tasks.withType<Sign>().configureEach {
        isRequired = false
    }
}
