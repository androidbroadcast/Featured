package dev.androidbroadcast.featured.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class CatalogTest {
    private val declaration =
        FeaturedExtension()
            .apply {
                flags("Checkout") {
                    "enabled"("checkout", false) { description("Оформление") }
                }
            }.declarations()
            .single()
    private val profiles = setOf("qa", "dev", "prod")

    private fun resolve(
        lines: List<String>,
        profile: String,
        field: FlagSchema = declaration,
    ): Selection = selectCatalog(listOf(field), lines, profile, profiles, "app").getValue(field.symbol)

    @Test
    fun eachProfileReplacesTheEntireMode() {
        val catalog =
            Catalog().apply {
                "checkout" {
                    remote("live|key", Resolver.AllOf, true)
                    profile("dev", "qa") { local() }
                }
            }
        val lines = catalog.rows(":owner")
        assertEquals(Selection(Mode(remote = "live|key", resolver = Resolver.AllOf, default = true), ":owner/base"), resolve(lines, "prod"))
        for (profile in listOf("dev", "qa")) {
            assertEquals(Selection(Mode(), ":owner/$profile"), resolve(lines.reversed(), profile))
        }
        assertEquals(Mode(), resolve(emptyList(), "qa").mode)
        assertEquals(declaration, FlagSchema.read(declaration.row()))
        assertEquals("Оформление", declaration.description)
    }

    @Test
    fun rejectsConflictsAndUnknownProfilesEvenWhenAnotherProfileIsActive() {
        fun records(owner: String) = Catalog().apply { "checkout" { force(false) } }.rows(owner)
        val conflict = assertFailsWith<IllegalArgumentException> { resolve(records(":a") + records(":b"), "prod") }
        assertContains(conflict.message.orEmpty(), "[:a, :b]")
        assertFailsWith<IllegalArgumentException> { resolve(records(":a"), "prod", declaration.copy(key = "other")) }
        assertFailsWith<IllegalArgumentException> { resolve(records(":a"), "prod", declaration.copy(catalog = false)) }
        assertFailsWith<IllegalArgumentException> { resolve(emptyList(), "prod", declaration.copy(required = true)) }
        val typo =
            Catalog().apply {
                "checkout" {
                    local()
                    profile("prodd") { force(false) }
                }
            }
        assertFailsWith<IllegalArgumentException> { resolve(typo.rows(":a"), "dev") }
    }

    @Test
    fun neitherMissingNorRepeatedModesAreImplicit() {
        assertFailsWith<IllegalArgumentException> { Catalog().apply { "key" { profile("qa") { local() } } } }
        assertFailsWith<IllegalArgumentException> {
            Catalog().apply {
                "key" {
                    local()
                    force(false)
                }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            Catalog().apply {
                "key" {
                    local()
                    profile("qa", "qa") { force(true) }
                }
            }
        }
        assertFailsWith<IllegalArgumentException> { Catalog().apply { "key" { remote(" ") } } }
        assertFailsWith<IllegalArgumentException> {
            Catalog().apply {
                "key" { local() }
                "key" { local() }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            Catalog().apply {
                "key" {
                    local()
                    profile("dev") {}
                }
            }
        }
        assertFailsWith<IllegalArgumentException> { "cfg1|invalid".configParts() }
    }

    @Test
    fun configurationOnlyProducerAndIsolatedTest() {
        val config =
            Catalog().apply {
                "checkout" {
                    force(false)
                    profile("dev") { remote("demo") }
                }
            }
        assertTrue(config.sources(":catalog").isNotEmpty())
        val records = config.rows(":catalog")
        val field = declaration.copy(required = true)
        assertEquals(false, testModes(records + field.row()).getValue(field.symbol).force)
        assertEquals(Mode(remote = "demo"), testModes(records + field.row(), "dev").getValue(field.symbol))
        assertEquals(Mode(force = false), testModes(records + field.row(), "prod").getValue(field.symbol))
        assertNull(testModes(listOf(field.row())).getValue(field.symbol).force)
        assertEquals(Mode(), testModes(listOf(field.row()), "dev").getValue(field.symbol))
        assertEquals(Mode(remote = "demo"), resolve(records, "dev").mode)
    }

    @Test
    fun isolatedTestSelectsCompleteModesFromItsOwnPartialGraph() {
        val catalog =
            Catalog().apply {
                "checkout" {
                    remote("live", Resolver.AllOf, true)
                    profile("dev") { local() }
                    profile("prod") { force(false) }
                }
                "absent.in.test" { local() }
            }
        val rows = catalog.rows(":testCatalog") + declaration.row()
        assertEquals(Mode(), testModes(rows.reversed(), "dev").getValue(declaration.symbol))
        assertEquals(Mode(force = false), testModes(rows, "prod").getValue(declaration.symbol))
        assertEquals(Mode(remote = "live", resolver = Resolver.AllOf, default = true), testModes(rows).getValue(declaration.symbol))
        val conflict = assertFailsWith<IllegalArgumentException> { testModes(rows + catalog.rows(":other"), "dev") }
        assertContains(conflict.message.orEmpty(), "Conflicting configs for checkout")
    }

    @Test
    fun isolatedTestProfilesAreScopedToTheModuleAndOptionalTask() {
        val extension = FeaturedExtension()
        assertEquals("", extension.testProfileFor("testDebugUnitTest"))
        extension.testProfile("dev")
        extension.testProfile("prod", task = "testReleaseUnitTest")
        assertEquals("dev", extension.testProfileFor("testDebugUnitTest"))
        assertEquals("prod", extension.testProfileFor("testReleaseUnitTest"))
        assertNull(extension.product)
        assertFailsWith<IllegalArgumentException> { extension.testProfile("prod") }
        assertFailsWith<IllegalArgumentException> { extension.testProfile("other", task = "testReleaseUnitTest") }
        assertFailsWith<IllegalArgumentException> { FeaturedExtension().testProfile("../bad") }
        assertFailsWith<IllegalArgumentException> { FeaturedExtension().testProfile("dev", task = "") }
    }
}
