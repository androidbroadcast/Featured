package dev.androidbroadcast.featured.gradle

import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class ProductPoliciesTest {
    private val field =
        FlagSchema(
            "sample.Checkout",
            "express",
            "key|\n€",
            "Boolean",
            "isExpress",
            "sample",
            "false",
            null,
            Resolver.Standard,
            catalog = true,
        )

    @Test
    fun typedProfilesAreScopedAndBoundExactlyOnce() {
        val product = ProductPolicies()
        val qa =
            product.profile("qa") {
                overrides()
                inspector()
            }
        val release =
            product.profile("release") {
            }
        assertTrue(qa.enableInspector && qa.enableOverrides)
        assertFalse(release.enableInspector || release.enableOverrides)
        product.android("demoDebug", qa)
        product.ios("iosArm64", "releaseFramework", release)
        product.desktop("local", qa)
        product.desktop("distribution", release)
        val variants = setOf("demoDebug")
        val binaries = setOf("iosArm64" to "releaseFramework")
        product.validate(variants, binaries, true)
        assertFailsWith<IllegalArgumentException> { product.validate(emptySet(), binaries, true) }
        assertFailsWith<IllegalArgumentException> { product.validate(variants, emptySet(), true) }
        assertFailsWith<IllegalArgumentException> { product.validate(variants, binaries, false) }
        assertFailsWith<IllegalArgumentException> { product.android("demoDebug", release) }
        assertFailsWith<IllegalArgumentException> { product.ios("iosArm64", "releaseFramework", qa) }
        assertFailsWith<IllegalArgumentException> { product.desktop("typo", qa) }
        assertFailsWith<IllegalArgumentException> { ProductPolicies().android("demoDebug", qa) }
        assertFailsWith<IllegalArgumentException> { product.profile("qa") {} }
        assertFailsWith<IllegalArgumentException> { product.profile("../invalid") {} }
    }

    @Test
    fun oneSymbolBindsBothFactoryAndGetterForEveryBackend() {
        val ext =
            FeaturedExtension().apply {
                packageName = "sample"
                flags("Checkout") {
                    "express"(field.key, false) {
                        description("sample")
                        getter = "isExpress"
                    }
                }
            }
        assertEquals(field, ext.declarations().single())
        assertEquals(field, FlagSchema.read(field.row()))
        assertNotEquals(field.symbol, field.copy(key = "other").symbol)
        assertNotEquals(field.symbol, field.copy(required = true).symbol)
        val common = ext.render(":feature", null, true).values.single()
        assertContains(common, field.row())
        assertFalse(common.contains(field.symbol))
        for (native in listOf(false, true)) {
            val source = ext.render(":feature", Context("platform", true), false, native).values.single()
            assertEquals(2, source.windowed(field.call(native).length).count { it == field.call(native) })
            assertFalse(source.contains("@FeaturedConstant"))
        }
    }

    @Test
    fun rejectPrelinkedDependenciesBeforeTheApplicationAddsItsOwnClasses() {
        val writer = ClassWriter(0)
        val symbol = LINK_PACKAGE.replace('.', '/') + "/" + field.symbol
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, symbol, null, "java/lang/Object", null)
        writer.visitEnd()
        val error =
            assertFailsWith<IllegalArgumentException> {
                ClasspathIndex().scan(writer.toByteArray(), "first-product.jar", application = true)
            }
        assertContains(error.message.orEmpty(), "first-product.jar")
        assertContains(error.message.orEmpty(), field.symbol)
    }

    @Test
    fun schemaIsValidatedAgainstTheClassAndTheOriginalKeys() {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "sample/Checkout", null, "java/lang/Object", null)
        val info = writer.visitAnnotation("Ldev/androidbroadcast/featured/FeaturedKeys;", false)
        info.visit("owner", ":owner")
        info.visitArray("keys").apply {
            visit(null, field.key)
            visitEnd()
        }
        info.visitArray("schema").apply {
            visit(null, field.row())
            visitEnd()
        }
        info.visitEnd()
        writer.visitEnd()
        val index = ClasspathIndex()
        index.scan(writer.toByteArray(), "sample.jar", application = true)
        val binary = index.groups.single()
        val result = validateSchema(binary.rows, binary.name, binary.keys, binary.owner)
        assertEquals(listOf(field), result)
        assertFailsWith<IllegalArgumentException> { validateSchema(emptyList(), field.group, listOf(field.key), "lib") }
        assertFailsWith<IllegalArgumentException> { validateSchema(listOf(field.row()), "rewritten", listOf(field.key), "lib") }
        assertFailsWith<IllegalArgumentException> { validateSchema(listOf(field.row()), field.group, listOf("old"), "lib") }
        assertFailsWith<IllegalArgumentException> { FlagSchema.read("1" + field.row().drop(1)) }
    }
}
