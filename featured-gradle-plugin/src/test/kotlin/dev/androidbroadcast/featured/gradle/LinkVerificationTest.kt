package dev.androidbroadcast.featured.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal class LinkVerificationTest {
    @get:Rule val temp = TemporaryFolder()

    private val flag =
        FlagSchema(
            "sample.Checkout",
            "express",
            "key|\n€",
            "Boolean",
            "isExpress",
            null,
            "false",
            null,
            Resolver.Standard,
            catalog = true,
        )
    private val prefix = LINK_PACKAGE.replace('.', '/') + "/"

    // Keep method signatures unchanged across all builds. An unused constant pool
    // entry for another policy must not count as a call.
    private fun producer(
        schema: Boolean = true,
        reference: FlagSchema = flag,
        constant: Int = Opcodes.ICONST_0,
    ) {
        JarOutputStream(temp.root.resolve("producer.jar").outputStream()).use { jar ->
            val group = ClassWriter(0)
            group.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "sample/Checkout", null, "java/lang/Object", null)
            if (schema) {
                val keys = group.visitAnnotation("Ldev/androidbroadcast/featured/FeaturedKeys;", false)
                keys.visit("owner", ":owner")
                for ((name, value) in listOf("keys" to flag.key, "schema" to flag.row())) {
                    keys.visitArray(name).apply {
                        visit(null, value)
                        visitEnd()
                    }
                }
                keys.visitEnd()
            }
            group.visitEnd()
            jar.putNextEntry(JarEntry("sample/Checkout.class"))
            jar.write(group.toByteArray())
            jar.closeEntry()

            val code = ClassWriter(0)
            code.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "sample/ReadKt", null, "java/lang/Object", null)
            code.newClass(prefix + "FlagUnused")
            code.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "read", "()I", null, null).apply {
                visitCode()
                visitInsn(constant)
                visitMethodInsn(Opcodes.INVOKESTATIC, prefix + reference.symbol, "decision", "()I", false)
                visitInsn(Opcodes.IADD)
                visitInsn(Opcodes.IRETURN)
                visitMaxs(2, 0)
                visitEnd()
            }
            code.visitEnd()
            jar.putNextEntry(JarEntry("sample/ReadKt.class"))
            jar.write(code.toByteArray())
            jar.closeEntry()
        }
    }

    private fun projectsWithBindingCheck() {
        producer()
        temp.newFile("settings.gradle.kts").writeText("rootProject.name = \"links\"\ninclude(\":sample\", \":reader\")")
        temp.newFile("gradle.properties").writeText("kotlin.stdlib.default.dependency=false\n")
        for (module in listOf("sample", "reader")) {
            val app = module == "sample"
            val platform = if (app) "com.android.application" else "java-library"
            val plugin = if (app) "dev.androidbroadcast.featured.application" else "dev.androidbroadcast.featured"
            temp.newFolder(module).resolve("build.gradle.kts").writeText(
                """
                plugins {
                    id("$platform")
                    id("$plugin") apply false
                }
                apply<dev.androidbroadcast.featured.gradle.FeaturedBindingCheckPlugin>()
                if (providers.gradleProperty("configured").isPresent) {
                    pluginManager.apply("$plugin")
                    providers.gradleProperty("$module.task").orNull?.let { taskName ->
                        extensions.configure<dev.androidbroadcast.featured.gradle.FeaturedExtension> {
                            testProfile("dev", task = taskName)
                        }
                    }
                }
                ${if (app) """android { namespace = "example.sample"; compileSdk = 37 }""" else ""}
                dependencies { testImplementation(fileTree("libs")) }
                if (!providers.gradleProperty("noFlags").isPresent) {
                    dependencies { implementation(files("../producer.jar")) }
                }
                if (providers.gradleProperty("prebound").isPresent) {
                    dependencies { testRuntimeOnly(files("../bindings.jar")) }
                }
                """.trimIndent(),
            )
        }
    }

    @Test
    fun conventionCheckDiagnosesAnUnboundAppAndReaderBeforeExecution() {
        projectsWithBindingCheck()

        fun runner(vararg args: String) =
            GradleRunner
                .create()
                .withProjectDir(temp.root)
                .withPluginClasspath()
                .withArguments("--configuration-cache", "--offline", *args)

        val app = ":sample:preDebugBuild"
        val reader = ":reader:test"
        runner("-PnoFlags", app, reader).build()
        assertEquals(TaskOutcome.NO_SOURCE, runner(reader).build().task(reader)?.outcome)

        // Use the test process's own JUnit jars so the standalone build stays offline.
        val libs = temp.newFolder("reader", "libs")
        for (type in listOf(Test::class.java, org.hamcrest.Matcher::class.java)) {
            val location = type.protectionDomain.codeSource.location
            val jar = File(location.toURI())
            jar.copyTo(libs.resolve(jar.name))
        }
        temp.newFolder("reader", "src", "test", "java").resolve("ReaderTest.java").writeText(
            """
            public class ReaderTest {
                @org.junit.Test public void flagRead() { sample.ReadKt.read(); }
            }
            """.trimIndent(),
        )
        val result = runner(app, reader, "--continue").buildAndFail()
        val missing = result.output
        assertContains(missing, "Missing Featured policy binding $LINK_PACKAGE.${flag.symbol}")
        assertContains(missing, ":sample / debug")
        assertContains(missing, "Apply 'dev.androidbroadcast.featured.application'")
        assertContains(missing, ":reader / test")
        assertContains(missing, "Apply 'dev.androidbroadcast.featured'")
        assertNull(result.task(reader))

        val supplied = temp.newFile("bindings.jar")
        writeBindings(supplied, mapOf(flag.symbol to null))
        assertContains(runner("-Pprebound", reader).buildAndFail().output, "Missing Featured policy binding")
        writeBindings(supplied, mapOf(flag.symbol to Mode()))
        assertContains(runner("-Pprebound", reader).build().output, "Reusing configuration cache")

        val valid = runner("-Pconfigured", "--rerun-tasks", ":sample:generateFeaturedPolicyDebug", reader).build()
        assertEquals(TaskOutcome.SUCCESS, valid.task(reader)?.outcome)
        assertFalse("checkFeaturedBindings" in valid.output)
        assertContains(valid.output, ":reader:generateFeaturedJvmTestPolicy")
        val classes =
            temp.root
                .resolve("sample/build")
                .walk()
                .single { it.extension == "jar" && it.parentFile.name == "generateFeaturedPolicyDebug" }
        for (jar in listOf(classes, temp.root.resolve("reader/build/featured/contracts/TestPolicy.jar"))) {
            ZipFile(jar).use { assertNotNull(it.getEntry("$prefix${flag.symbol}.class")) }
        }

        val typo = runner("-Pconfigured", "-Preader.task=typo", reader).buildAndFail().output
        assertContains(typo, "Unknown Featured test tasks in :reader: [typo]")
        val product = runner("-Pconfigured", "-Psample.task=testDebugUnitTest", app).buildAndFail().output
        assertContains(product, "featured.testProfile is only for isolated library tests in :sample")
    }

    @Test
    fun strippedMetadataAndChangedCallsFailBeforePackagingEvenWithCachedTasks() {
        temp.newFile("settings.gradle.kts").writeText("rootProject.name = \"links\"")
        temp.newFile("gradle.properties").writeText("kotlin.stdlib.default.dependency=false\n")
        temp.newFile("build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
                id("dev.androidbroadcast.featured.application")
            }
            android { namespace = "sample.app"; compileSdk = 37 }
            dependencies { implementation(files("producer.jar")) }
            featured {
                compilerPlugin { enabled = false }
                profiles {
                    val prod = profile("prod") {  }
                    android("debug", prod)
                    android("release", prod)
                }
            }
            """.trimIndent(),
        )
        val task = ":verifyFeaturedKeysDebug"

        fun runner() =
            GradleRunner
                .create()
                .withProjectDir(temp.root)
                .withPluginClasspath()
                .withArguments("--configuration-cache", "--build-cache", "--offline", task)

        producer()
        runner().build()
        producer(constant = Opcodes.ICONST_1)
        val ordinary = runner().build()
        assertContains(ordinary.output, "Reusing configuration cache")
        assertEquals(TaskOutcome.UP_TO_DATE, ordinary.task(task)?.outcome)

        val changed = flag.copy(default = "true")
        producer(reference = changed)
        val stale = runner().buildAndFail().output
        assertContains(stale, "Missing Featured schema for $LINK_PACKAGE.${changed.symbol}")
        assertContains(stale, "producer.jar (sample/ReadKt)")

        producer(schema = false)
        val stripped = runner().buildAndFail().output
        assertContains(stripped, "Missing Featured schema for $LINK_PACKAGE.${flag.symbol}")
        assertContains(stripped, "producer.jar (sample/ReadKt)")
        producer()
        runner().build()
    }
}
