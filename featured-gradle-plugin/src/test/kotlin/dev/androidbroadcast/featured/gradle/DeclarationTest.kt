package dev.androidbroadcast.featured.gradle

import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

internal class DeclarationTest {
    private val qa = Context("qaDebug", false)

    private fun validate(block: FlagGroup.() -> Unit) =
        FeaturedExtension().apply { flags("Flags", block) }.validate(":app", setOf(qa), true)

    @Test
    fun rejectsAmbiguity() {
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("same", 0)
                "y"("same", 0)
            }
        }
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("one", 0)
                "y"("two", 0) { getter = "getX" }
            }
        }
        assertFailsWith<IllegalArgumentException> { validate { "x"("x", 0) { defaultFor("debug", 1) } } }
        assertFailsWith<IllegalArgumentException> { validate { "x"("x", 0) { defaultFor(target("qaDebug"), 1) } } }
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("x", 0) {
                    defaultFor("qaDebug", 1)
                    forceFor("qaDebug", 2)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("x", 0) {
                    resolverFor("qaDebug", Resolver.DefaultOnly)
                    forceFor("qaDebug", 2)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("x", 0) {
                    remoteKey("a")
                    resolver(Resolver.AnyOf)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> { validate { "x"("x", false) { resolver(Resolver.AllOf) } } }
        assertFailsWith<IllegalArgumentException> { validate { "x"("x", false) { resolver(Resolver.RemoteRequired) } } }
        assertFailsWith<IllegalArgumentException> {
            validate {
                "x"("x", 0) {
                    defaultFor("qaDebug", 1)
                    defaultFor("qaDebug", 1)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> { validate { "x"("x", Double.NaN) } }
        assertFailsWith<IllegalStateException> { validate { "x"("x", 1f) } }
    }

    @Test
    fun onlyExactForcesReceiveMetadata() {
        val ext =
            FeaturedExtension().apply {
                flags("Checkout") {
                    packageName = "demo.contract"
                    visibility = FeaturedVisibility.PUBLIC
                    "enabled"("enabled", true) { forceFor("qaDebug", false) }
                    "size"("limit", 20) {
                        defaultFor("qaDebug", 40)
                        resolverFor("qaDebug", Resolver.DefaultOnly)
                    }
                    "title"("title", "$" + "x\\\n\"") { getter = "titleText" }
                }
            }
        ext.validate(":lib", setOf(qa), false)
        val rendered = ext.render(":lib", qa, false)
        val source = rendered.getValue("demo/contract/Checkout.kt")
        assertContains(source, "public object Checkout")
        assertContains(source, "ConfigReader.titleText()")
        assertContains(source, "20, 40, null, Policy.DefaultOnly")
        assertEquals(1, source.lines().count { it.startsWith("@FeaturedConstant") })
        assertFalse(
            ext
                .render(":lib", Context("prodRelease", false), false)
                .values
                .single()
                .contains("@FeaturedConstant"),
        )
        assertEquals("\"\\$\"", "$".quoted())
    }

    @Test
    fun booleanFlagsHaveOneReadPathAcrossAndroidAndKmp() {
        val ios = Context("iosArm64", true)
        val ext =
            FeaturedExtension().apply {
                flags("Checkout") {
                    "express"("express", false) {
                        remoteKey("express")
                        forceFor("qaDebug", true)
                        forceFor(target("iosArm64"), false)
                    }
                    "gift"("gift", false) { remoteKey("gift") }
                    "limit"("limit", 10)
                }
            }
        ext.validate(":lib", setOf(qa, ios), false)

        fun source(
            context: Context?,
            common: Boolean = false,
        ) = ext.render(":lib", context, common).values.single()

        val android = source(qa)
        val common = source(null, true)
        for (text in listOf(android, common)) {
            assertContains(text, "public val express: FeatureFlag")
            assertContains(text, "public val gift: FeatureFlag")
            assertFalse("val express: Boolean" in text)
            assertFalse("val gift: Boolean" in text)
            assertContains(text, "ConfigGroup.Snapshot(_captured)")
            assertContains(text, "public val limit: Int")
            assertContains(text, "listOf(Checkout.express.parameter(), Checkout.gift.parameter(), Checkout.limit)")
        }
        assertContains(common, "fun createCheckout_express(): FeatureFlag")
        val native = source(ios)
        assertContains(android, "ConfigReader.isExpressEnabled(): Boolean = true")
        assertContains(native, "ConfigReader.isExpressEnabled(): Boolean = false")
        for (text in listOf(android, native, source(null))) {
            assertContains(text, "ConfigReader.isGiftEnabled(): Boolean = this[Checkout.gift.parameter()]")
        }
        assertContains(source(null), "ConfigReader.isExpressEnabled(): Boolean = this[Checkout.express.parameter()]")
    }

    @Test
    fun binaryMetadataIsReadWithoutLoadingClasses() {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "sample/Flags", null, "java/lang/Object", null)
        val info = writer.visitAnnotation("Ldev/androidbroadcast/featured/FeaturedKeys;", false)
        val values = info.visitArray("keys")
        values.visit(null, "checkout.enabled")
        values.visit(null, "checkout.limit")
        values.visitEnd()
        info.visit("owner", ":library")
        info.visitEnd()
        writer.visitEnd()
        val found = mutableMapOf<String, String>()
        val groups = mutableSetOf<String>()
        readKeys(writer.toByteArray(), groups) { key, owner -> found[key] = owner }
        assertEquals(mapOf("checkout.enabled" to ":library", "checkout.limit" to ":library"), found)
        assertEquals(setOf("sample/Flags"), groups)
    }

    @Test
    fun inspectorRequiresExactApplicationVariants() {
        val extension = FeaturedExtension()
        extension.validate(":app", setOf(qa), true)
        extension.inspector { enableFor("qaDebug") }
        extension.validate(":app", setOf(qa), true)
        assertFailsWith<IllegalArgumentException> { extension.validate(":lib", setOf(qa), false) }
        assertFailsWith<IllegalArgumentException> { extension.validate(":app", setOf(Context("prodDebug", false)), true) }
        extension.inspector { enableFor("debug") }
        val error = assertFailsWith<IllegalArgumentException> { extension.validate(":app", setOf(qa), true) }
        assertContains(error.message.orEmpty(), "Unknown inspector variants: [debug]")
    }
}
