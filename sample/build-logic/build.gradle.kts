plugins {
    alias(libs.plugins.kotlinJvm)
    `java-gradle-plugin`
}

kotlin { jvmToolchain(17) }

dependencies {
    compileOnly("dev.androidbroadcast.featured:featured-gradle-plugin")
}

gradlePlugin {
    plugins {
        create("checkoutLab") {
            id = "checkout-lab.policies"
            implementationClass = "sample.CheckoutPolicies"
        }
    }
}
