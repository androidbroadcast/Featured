package dev.androidbroadcast.featured.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

internal class LinkVerificationTest {
    @get:Rule val temp = TemporaryFolder()

    private val flag =
        FlagSchema(
            "sample.Checkout",
            "express",
            "key|\n€",
            "Boolean",
            "isExpress",
            FlagCategory.Experimental,
            "false",
            null,
            Resolver.Standard,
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

    @Test
    fun strippedMetadataAndChangedCallsFailBeforePackagingEvenWithCachedTasks() {
        temp.newFile("settings.gradle.kts").writeText("rootProject.name = \"links\"")
        temp.newFile("gradle.properties").writeText("kotlin.stdlib.default.dependency=false\n")
        temp.newFile("build.gradle.kts").writeText(
            """
            import dev.androidbroadcast.featured.gradle.FlagCategory
            plugins {
                id("com.android.application")
                id("dev.androidbroadcast.featured.application")
            }
            android { namespace = "sample.app"; compileSdk = 37 }
            dependencies { implementation(files("producer.jar")) }
            featured {
                compilerPlugin { enabled = false }
                policies {
                    val prod = profile("prod") { policy(FlagCategory.Experimental) { dynamic() } }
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
