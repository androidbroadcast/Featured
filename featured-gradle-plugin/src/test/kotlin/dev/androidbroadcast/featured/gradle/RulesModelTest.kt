package dev.androidbroadcast.featured.gradle

import org.gradle.testfixtures.ProjectBuilder
import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class RulesModelTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun editorOnlySuggestsBooleansAvailableInEveryOutputOfTheProfile() {
        val project = ProjectBuilder.builder().withProjectDir(temp.root).build()
        val generator = project.tasks.register("prepareTypes", GenerateFeaturedRulesApi::class.java).get()
        val flag =
            FlagSchema("app.Flags", "fast", "fast", "Boolean", "isFast", FlagCategory.Experimental, "false", null, Resolver.Standard)
        val number = flag.copy(type = "Int", name = "limit", category = null, default = "12")
        val debug = temp.newFile("debug")
        val release = temp.newFile("release")
        debug.writeText(listOf(flag, number, flag.copy(name = "preview")).joinToString("\n") { it.row() })
        release.writeText(listOf(flag, number, flag.copy(name = "archive")).joinToString("\n") { it.row() })
        generator.schemas.from(debug, release)
        val directory = temp.newFolder("api")
        generator.directory.set(directory)
        generator.generate()
        val code = directory.resolve("RulesApi.kt").readText()
        assertContains(code, "object fast : FlagRef")
        for (excluded in listOf("limit", "archive", "preview", "fun main(", "rules.configure()")) {
            assertFalse(excluded in code)
        }
    }

    @Test
    fun cleanModelIncludesBothRootsAndRegeneratesForRenamedAndRemovedFlagsWithoutRunningRules() {
        temp.newFile("settings.gradle.kts").writeText("rootProject.name = \"types\"")
        temp.newFile("gradle.properties").writeText("kotlin.stdlib.default.dependency=false\n")
        temp.newFolder("src", "featured", "prod").resolve("Rules.kt").writeText(
            """
            package featured.rules

            fun ProductRules.configure() {
                error("Never execute rules during import")
            }
            """.trimIndent(),
        )
        temp.newFile("build.gradle.kts").writeText(
            """
            import dev.androidbroadcast.featured.gradle.FlagCategory
            plugins {
                idea
                id("com.android.application")
                id("dev.androidbroadcast.featured.application")
            }
            android { namespace = "sample.app"; compileSdk = 37 }
            val key = providers.gradleProperty("key").getOrElse("fast")
            featured {
                compilerPlugin { enabled = false }
                flags("Options") {
                    "other"(key = "other", default = false) { category(FlagCategory.Rollout) }
                    if (key.isNotEmpty()) key(key = "option", default = false) { category(FlagCategory.Experimental) }
                }
                policies {
                    val prod = profile("prod") {
                        policy(FlagCategory.Experimental) { dynamic() }
                        policy(FlagCategory.Rollout) { dynamic() }
                    }
                    android("debug", prod)
                    android("release", prod)
                }
            }
            afterEvaluate {
                val rules = file("src/featured/prod")
                val generated = file("build/featured/rules/prod/rules-api")
                check(idea.module.sourceDirs.containsAll(listOf(rules, generated)))
                check(generated in idea.module.generatedSourceDirs)
                val app = android.sourceSets.toList().flatMap { it.java.directories + it.kotlin.directories }.map { file(it) }
                check(rules !in app && generated !in app)
            }
            """.trimIndent(),
        )
        val api = temp.root.resolve("build/featured/rules/prod/rules-api/RulesApi.kt")

        fun run(vararg args: String) =
            GradleRunner
                .create()
                .withProjectDir(temp.root)
                .withPluginClasspath()
                .withArguments("--configuration-cache", "--offline", "--build-cache", *args)
                .build()

        val task = "prepareFeaturedRulesProd"
        run("help")
        assertFalse(api.exists())
        run(task)
        assertContains(api.readText(), "object fast : FlagRef")
        assertContains(run(task).output, "Configuration cache entry reused")
        run(task, "-Pkey=express")
        assertContains(api.readText(), "object express : FlagRef")
        assertFalse("object fast " in api.readText())
        run(task, "-Pkey=")
        assertFalse("object express " in api.readText())
        assertTrue("object other : FlagRef" in api.readText())
    }
}
