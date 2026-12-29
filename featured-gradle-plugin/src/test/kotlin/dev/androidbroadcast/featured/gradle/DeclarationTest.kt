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
        val index = ClasspathIndex()
        index.scan(writer.toByteArray(), "library.jar", application = false)
        val group = index.groups.single()
        assertEquals("sample/Flags", group.name)
        assertEquals(":library", group.owner)
        assertEquals(listOf("checkout.enabled", "checkout.limit"), group.keys)
    }

    @Test
    fun inspectorUsesDeclarationNamesWithoutEncodingBuildDefaultsOrPolicy() {
        val flag =
            FlagSchema(
                "sample.CheckoutFlags",
                "express",
                "key\$1",
                "Boolean",
                "useExpress",
                "Experimental",
                "false",
                "backend",
                Resolver.RemoteRequired,
            )
        val setting = flag.copy(name = "title", key = "quote\"", type = "String", description = null, getter = "titleText")
        val rows = listOf(setting.row(), flag.row())
        val output = inspectorDeclarations(rows, "private")
        assertEquals(output, inspectorDeclarations(rows.reversed(), "private"))
        assertContains(
            output,
            "put(${flag.key.quoted()}, InspectorDeclaration(\"sample.CheckoutFlags.express\", \"useExpress\", \"Experimental\"))",
        )
        assertContains(output, "put(${setting.key.quoted()}, InspectorDeclaration(\"sample.CheckoutFlags.title\", \"titleText\", null))")
        assertFalse(output.contains("backend"))
        assertFalse(output.contains("RemoteRequired"))
        assertContains(inspectorDeclarations(emptyList(), "public"), "public fun generatedInspectorDeclarations()")
    }

    @Test
    fun inspectorEmitsOnlyTheSelectedCatalogOriginAndExplicitBuildInformation() {
        val field = FlagSchema("demo.Flags", "banner", "demo.banner", "Boolean", "isBanner", null, "false", null, Resolver.Standard, true)
        val catalog =
            Catalog().apply {
                "demo.banner" {
                    remote("internal_remote")
                    profile("development") { local() }
                }
            }
        val rows = listOf(field.row()) + catalog.rows(":rules")
        val source = inspectorDeclarations(rows, "public", ":app / debug", "development")
        assertContains(source, "profile development from :rules")
        assertContains(source, ":app / debug")
        assertFalse("internal_remote" in source)
        assertContains(inspectorDeclarations(rows, "public", ":app / release", "production"), "base from :rules")
        assertFalse("development" in inspectorDeclarations(rows, "private"))
        assertContains(nativeInspectorSource(listOf("demo/Flags"), false), "GeneratedOverrideGroups")
        assertFalse("compose" in overrideEditorSource(false))
    }

    @Test
    fun largeInspectorCatalogKeepsEveryDeclarationAcrossGeneratedMethods() {
        val rows =
            (0..256).map { index ->
                FlagSchema(
                    "catalog.Flags",
                    "limit$index",
                    "limit.$index",
                    "Int",
                    "getLimit$index",
                    null,
                    "42",
                    null,
                    Resolver.Standard,
                ).row()
            }
        val source = inspectorDeclarations(rows, "private")
        val entries = source.lines().filter { it.startsWith("    put(") }
        assertEquals(rows.size, entries.size)
        assertEquals(rows.size, entries.distinct().size)
        for (index in 0..2) assertContains(source, "    declarations$index()")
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
