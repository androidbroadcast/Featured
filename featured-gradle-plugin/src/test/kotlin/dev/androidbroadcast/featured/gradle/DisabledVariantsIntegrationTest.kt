package dev.androidbroadcast.featured.gradle

import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

internal class DisabledVariantsIntegrationTest {
    @get:Rule val temp = TemporaryFolder()

    private fun fixture() {
        temp.root.resolve("settings.gradle.kts").writeText("rootProject.name = \"fixture\"\ninclude(\":app\", \":lib\")")
        for (app in listOf(true, false)) {
            val module = if (app) "app" else "lib"
            val android = if (app) "application" else "library"
            val plugin = if (app) "dev.androidbroadcast.featured.application" else "dev.androidbroadcast.featured"
            val release = if (app) "release" else "freeRelease"
            temp.newFolder(module).resolve("build.gradle.kts").writeText(
                """
                plugins {
                    id("com.android.$android")
                    id("$plugin") apply false
                }
                android {
                    namespace = "example.$module"
                    compileSdk = 37
                    if (${!app}) {
                        flavorDimensions += "edition"
                        productFlavors.create("free") { dimension = "edition" }
                    }
                }
                val filtered = providers.gradleProperty("filtered").isPresent
                val name = providers.gradleProperty("${module}Variant").getOrElse("$release")
                val conflict = providers.gradleProperty("conflict").isPresent
                if ($app) pluginManager.apply("$plugin")
                androidComponents.beforeVariants { if (filtered && it.buildType == "release") it.enable = false }
                if (${!app}) pluginManager.apply("$plugin")
                extensions.configure<dev.androidbroadcast.featured.gradle.FeaturedExtension> {
                    compilerPlugin { enabled = false }
                    flags("Options") {
                        "entry"("example.$module.entry", true) {
                            remoteKey("entry")
                            forceFor(name, false)
                            if (conflict) defaultFor(name, true)
                        }
                    }
                    if ($app) overrides { enableFor("release") }
                }
                """.trimIndent(),
            )
        }
    }

    private fun runner(vararg args: String) =
        GradleRunner
            .create()
            .withProjectDir(temp.root)
            .withPluginClasspath()
            .withArguments("--configuration-cache", "--offline", *args)

    @Test
    fun disabledVariantsAreKnownInEitherRegistrationOrderAndOnlyActiveVariantsGenerateCode() {
        fixture()

        fun filtered() =
            runner("-Pfiltered", ":app:generateConfigParamDebug", ":lib:generateConfigParamFreeDebug", "tasks", "--all").build()

        val result = filtered()
        assertFalse("generateConfigParamRelease" in result.output)
        assertFalse("generateConfigParamFreeRelease" in result.output)
        assertFalse("verifyFeaturedKeysRelease" in result.output)
        assertContains(filtered().output, "Reusing configuration cache")
        runner(":app:generateConfigParamRelease", ":lib:generateConfigParamFreeRelease").build()
        for ((module, debug, release) in listOf(Triple("app", "debug", "release"), Triple("lib", "freeDebug", "freeRelease"))) {
            fun source(variant: String) =
                temp.root.resolve("$module/build/generated/featured/$variant/dev/androidbroadcast/featured/generated/Options.kt").readText()

            assertFalse("@FeaturedConstant" in source(debug))
            assertContains(source(release), "@FeaturedConstant(\"false\")")
        }
    }

    @Test
    fun filteringPreservesExactNameAndConflictValidation() {
        fixture()

        fun failure(property: String) = runner("-Pfiltered", property, "help").buildAndFail().output

        assertContains(failure("-PappVariant=relaese"), "Unknown target or variant")
        assertContains(failure("-PlibVariant=release"), "Unknown target or variant")
        assertContains(failure("-Pconflict"), "Conflicting forceFor")
    }
}
