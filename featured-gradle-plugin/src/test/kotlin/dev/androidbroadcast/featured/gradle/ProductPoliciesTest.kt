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
    private val category = FlagCategory.Experimental
    private val field =
        FlagSchema("sample.Checkout", "express", "key|\n€", "Boolean", "isExpress", category, "false", "a|b", Resolver.AllOf)
    private val other = field.copy(name = "gift", key = "gift", category = FlagCategory.Rollout)
    private val number = field.copy(name = "limit", key = "limit", type = "Int", category = null, default = "12")
    private val categories = mapOf(category to Decision.OFF, FlagCategory.Rollout to Decision.DYNAMIC)

    @Test
    fun typedProfilesAreScopedAndBoundExactlyOnce() {
        val product = ProductPolicies()
        val qa =
            product.profile("qa") {
                policy(category) { dynamic() }
                overrides()
                inspector()
            }
        val release =
            product.profile("release") {
                policy(category) { force(false) }
                policy(FlagCategory.Rollout) { force(true) }
            }
        assertEquals(Decision.DYNAMIC, qa.decisions[category])
        assertEquals(Decision.OFF, release.decisions[category])
        assertEquals(Decision.ON, release.decisions[FlagCategory.Rollout])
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
    fun incompleteOrAmbiguousPoliciesNeverFallBackToDynamic() {
        val rules = ProductPolicies()
        assertFailsWith<IllegalArgumentException> { rules.profile("none") { policy(category) {} } }
        assertFailsWith<IllegalArgumentException> {
            rules.profile("two") {
                policy(category) {
                    dynamic()
                    force(true)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            rules.profile("repeat") {
                policy(category) { dynamic() }
                policy(category) { force(false) }
            }
        }
        val replacements = mapOf(field.path to Decision.ON)

        fun resolve(fields: List<FlagSchema>) = resolveProduct(fields, categories, replacements, "test")
        val resolved = resolve(listOf(other, field, number))
        assertEquals(Decision.ON, resolved[field])
        assertEquals(Decision.DYNAMIC, resolved[other])
        assertNull(resolved[number])
        assertEquals(resolved, resolve(listOf(field, number, other)))
        assertFailsWith<IllegalArgumentException> { resolve(listOf(other)) }
        assertFailsWith<IllegalArgumentException> { resolve(listOf(field.copy(category = null))) }
        assertFailsWith<IllegalArgumentException> { resolve(listOf(field, field.copy(key = "different"))) }
        assertFailsWith<IllegalArgumentException> { resolveProduct(listOf(field), emptyMap(), replacements, "test") }
    }

    @Test
    fun profileIsTheOnlySourceOfQaDependenciesInEitherDeclarationOrder() {
        val desktop = FeaturedExtension().apply { inspector { desktopDebug("test.Main") } }
        val android = FeaturedExtension().apply { overrides { enableFor("debug") } }
        val ios = FeaturedExtension().apply { inspector { iosDebug() } }
        for (setup in listOf(desktop, android, ios)) {
            assertFailsWith<IllegalArgumentException> { setup.policies {} }
        }
        val product = FeaturedExtension().apply { policies {} }
        assertFailsWith<IllegalArgumentException> { product.inspector { iosDebug() } }
        assertFailsWith<IllegalArgumentException> { product.overrides { enableFor("release") } }
    }

    @Test
    fun onlyBooleanCanOptInAndApplicationOwnsEveryVariant() {
        fun define(block: FlagGroup.() -> Unit) =
            FeaturedExtension().apply { flags("Group", block) }.validate(":owner", setOf(Context("release", false)), false)
        assertFailsWith<IllegalArgumentException> { define { "a"("a", 1) { category(FlagCategory.Rollout) } } }
        assertFailsWith<IllegalArgumentException> {
            define {
                "a"("a", false) {
                    category(FlagCategory.Rollout)
                    category(FlagCategory.Experimental)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            define {
                "a"("a", false) {
                    category(FlagCategory.Rollout)
                    forceFor("release", false)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            define {
                "a"("a", false) {
                    defaultFor("release", false)
                    category(FlagCategory.Rollout)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            define {
                "a"("a", false) {
                    category(FlagCategory.Rollout)
                    resolverFor("release", Resolver.Standard)
                }
            }
        }
    }

    @Test
    fun oneSymbolBindsBothFactoryAndGetterForEveryBackend() {
        val ext =
            FeaturedExtension().apply {
                packageName = "sample"
                flags("Checkout") {
                    "express"(field.key, false) {
                        remoteKey("a|b")
                        category(FlagCategory.Experimental)
                        resolver(Resolver.AllOf)
                        getter = "isExpress"
                    }
                }
            }
        assertEquals(field, ext.declarations().single())
        assertEquals(field, FlagSchema.read(field.row()))
        assertNotEquals(field.symbol, field.copy(key = "other").symbol)
        assertNotEquals(field.symbol, field.copy(category = FlagCategory.Rollout).symbol)
        val common = ext.render(":feature", null, true).values.single()
        assertContains(common, field.row())
        assertFalse(common.contains(field.symbol))
        for (native in listOf(false, true)) {
            val source = ext.render(":feature", Context("platform", true), false, native).values.single()
            assertEquals(2, source.windowed(field.call(native).length).count { it == field.call(native) })
            assertFalse(source.contains("@FeaturedConstant"))
        }
        val api = productRulesApi(listOf(field.path, other.path))
        assertContains(api, "object express : FlagRef")
        assertContains(api, "fun replace(flag: FlagRef")
        assertFalse(api.contains("replace(flag: String"))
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
        assertFailsWith<IllegalArgumentException> { FlagSchema.read("2" + field.row().drop(1)) }
    }
}
