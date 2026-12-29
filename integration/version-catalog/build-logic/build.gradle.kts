plugins { `java-gradle-plugin` }

dependencies { implementation(libs.featured.gradle.plugin) }

gradlePlugin {
    plugins {
        create("featuredReader") {
            id = "demo.featured-reader"
            implementationClass = "demo.FeaturedReader"
        }
    }
}
