package dev.androidbroadcast.featured.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

internal class ProjectIsolationIntegrationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun isolatedGenerationCachesAndRemovesDeletedFlags() {
        val root = temp.root
        root.resolve("settings.gradle.kts").writeText("rootProject.name = \"fixture\"\ninclude(\":library\")")
        root.resolve("gradle.properties").writeText("org.gradle.unsafe.isolated-projects=true\n")
        val module = temp.newFolder("library")
        val script = module.resolve("build.gradle.kts")

        fun configure(body: String) {
            script.writeText(
                """
                plugins {
                    id("org.jetbrains.kotlin.jvm")
                    id("dev.androidbroadcast.featured")
                }
                featured {
                    compilerPlugin { enabled = false }
                    flags("Options") { $body }
                }
                """.trimIndent(),
            )
        }
        val task = ":library:generateConfigParam"

        fun run() =
            GradleRunner
                .create()
                .withProjectDir(root)
                .withPluginClasspath()
                .withArguments(task, "--configuration-cache", "--build-cache", "--stacktrace")
                .build()
        configure("\"limit\"(\"items\", 42)")
        run()
        val second = run()
        assertContains(second.output, "Reusing configuration cache")
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(task)?.outcome)
        val file = module.resolve("build/generated/featured/commonMain/dev/androidbroadcast/featured/generated/Options.kt")
        assertContains(file.readText(), "42")
        file.delete()
        assertEquals(TaskOutcome.FROM_CACHE, run().task(task)?.outcome)
        configure("\"limit\"(\"items\", 17)")
        run()
        assertContains(file.readText(), "17")
        configure("")
        run()
        assertFalse(file.exists())
    }
}
