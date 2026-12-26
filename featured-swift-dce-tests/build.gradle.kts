import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider

plugins {
    alias(libs.plugins.kotlinJvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.kotlin.testJunit)
}

val swiftDceTestArguments = objects.newInstance(SwiftDceTestArguments::class.java)
swiftDceTestArguments.xcconfig.set(rootProject.layout.projectDirectory.file("iosApp/Configuration/Release.xcconfig"))
swiftDceTestArguments.fixture.set(layout.projectDirectory.file("src/test/swift/GuardedCheckout.swift"))
swiftDceTestArguments.requireSwiftDce.set(providers.gradleProperty("requireSwiftDce").orElse("false"))

tasks.named<Test>("test") {
    inputs.file(swiftDceTestArguments.xcconfig)
    inputs.file(swiftDceTestArguments.fixture)
    inputs.property("requireSwiftDce", swiftDceTestArguments.requireSwiftDce)
    jvmArgumentProviders.add(swiftDceTestArguments)
}

/**
 * Execution-time `-D` values for [SwiftFlagStrippingTest]. The xcconfig path is the sample Release configuration.
 */
abstract class SwiftDceTestArguments : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val xcconfig: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val fixture: RegularFileProperty

    @get:Input
    abstract val requireSwiftDce: Property<String>

    override fun asArguments(): Iterable<String> =
        listOf(
            "-Dfeatured.swiftDce.xcconfig=${xcconfig.get().asFile.absolutePath}",
            "-Dfeatured.swiftDce.fixture=${fixture.get().asFile.absolutePath}",
            "-Dfeatured.swiftDce.require=${requireSwiftDce.get()}",
        )
}
