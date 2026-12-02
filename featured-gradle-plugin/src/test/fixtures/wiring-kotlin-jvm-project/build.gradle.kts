plugins {
    // No explicit Kotlin version: withPluginClasspath() supplies the single Kotlin copy, so the
    // fixture compiles against the same Kotlin the plugin was built with. A separate `version`
    // would pull a second Kotlin from the fixture's repos and split the classloader in TestKit.
    id("org.jetbrains.kotlin.jvm")
    id("dev.androidbroadcast.featured")
}

featured {
    localFlags {
        boolean("dark_mode", default = false) {
            description = "Use \"Beta\" | \$5\nC:\\path"
            category = description
        }
        string("checkout_label", default = "Use \"Beta\" | \$5\nC:\\path")
        int("audit_count", default = 1)
    }
    remoteFlags {
        int("audit_count", default = 2)
    }
}

tasks.register<JavaExec>("verifyGeneratedFlags") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("WiringProofKt")
}
