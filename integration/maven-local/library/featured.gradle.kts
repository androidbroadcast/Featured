import dev.androidbroadcast.featured.gradle.FeaturedExtension
import dev.androidbroadcast.featured.gradle.FeaturedVisibility
import dev.androidbroadcast.featured.gradle.Resolver

extensions.configure<FeaturedExtension> {
    packageName = "qa.defaults"
    flags("LibraryFlags") {
        packageName = "qa.library"
        visibility = FeaturedVisibility.PUBLIC
        "entry"(key = "lib.entry", default = true) { forceFor("release", false) }
        "count"(key = "lib.count", default = 1) {
            defaultFor("debug", 2)
            defaultFor("release", 3)
            remoteKey("size")
        }
        "duration"(key = "lib.duration", default = 8000L)
        "factor"(key = "lib.factor", default = 0.5)
        "label"(key = "lib.label", default = "Hello") { getter = "readLabel" }
        "safe"(key = "lib.safe", default = true) { resolver(Resolver.DefaultOnly) }
    }
}

extensions.configure<FeaturedExtension> {
    flags("PolicyFlags") {
        packageName = "qa.rules"
        visibility = FeaturedVisibility.PUBLIC
        for ((prefix, base) in listOf("off" to false, "on" to true)) {
            for (policy in Resolver.entries) {
                "$prefix${policy.name}"(key = "rule.$prefix.${policy.name}", default = base) {
                    remoteKey("enabled")
                    resolver(policy)
                }
            }
        }
    }
}
