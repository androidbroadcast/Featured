// Exercise the plugin on a clean checkout before any local publication.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        for (artifact in listOf("featured-compiler-plugin", "featured-overrides", "featured-inspector")) {
            substitute(module("dev.androidbroadcast.featured:$artifact")).using(project(":$artifact"))
        }
    }
}
