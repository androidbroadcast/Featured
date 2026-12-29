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
            assertEquals(Selection(Mode(), ":owner/$profile", replacement = true), resolve(lines.reversed(), profile))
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
    fun moduleDefaultTravelsWithOnlyCatalogBooleansIncludingEarlierGroups() {
        val producer =
            FeaturedExtension().apply {
                flags("First") {
                    "late"("late", true)
                    "inlineFlag"("inline", true) { remoteKey("server") }
                    "number"("number", 3)
                }
                requireConfigByDefault()
                flags("Second") { "explicit"("explicit", false) }
            }
        val fields = producer.declarations()
        assertEquals(listOf(true, false, false, true), fields.map { it.required })
        val sources = producer.render(":strict", null, false).values.joinToString()
        for (field in fields) assertContains(sources, field.row())
        val mixed = fields + declaration
        val catalog = Catalog().apply { "explicit" { local() } }.rows(":configuration")
        val failure = assertFailsWith<IllegalArgumentException> { selectCatalog(mixed, catalog, "qa", profiles, "app") }
        assertContains(failure.message.orEmpty(), "Missing required config for late")
        assertContains(failure.message.orEmpty(), "First.late")
        val other = Catalog().apply { "late" { local() } }.rows(":other")
        val selections = selectCatalog(mixed, catalog + other, "qa", profiles, "app")
        assertEquals("declaration", selections.getValue(declaration.symbol).source)
        assertEquals(":other/base", selections.getValue(fields.first().symbol).source)
        assertEquals(Mode(), testModes(fields.map { it.row() }).getValue(fields.first().symbol))
    }

    @Test
    fun profileRulesCheckFinalCatalogModesAndExactKeys() {
        val prod =
            ProductProfile("prod").apply {
                allowModes(FlagMode.FORCED_OFF)
                allowModes("rollout", FlagMode.REMOTE)
            }
        val fields = listOf(declaration, declaration.copy(name = "rollout", key = "rollout"))

        fun verify(
            config: FlagConfig.() -> Unit,
            resolver: Resolver = Resolver.Standard,
        ) {
            val base = Catalog().apply { "checkout"(config) }
            val other = Catalog().apply { "rollout" { remote("remote", resolver) } }
            val rows = other.rows(":other") + base.rows(":flags")
            selectCatalog(fields, rows, "dev", profiles, "dev")
            selectCatalog(fields, rows, "prod", profiles, "app/release", prod.allowed)
        }
        val correct: FlagConfig.() -> Unit = {
            local()
            profile("prod") { force(false) }
        }
        verify(correct)
        val missing = assertFailsWith<IllegalArgumentException> { verify({ local() }) }
        for (text in listOf("Checkout.enabled", "checkout", "LOCAL", "allowModes", "FORCED_OFF", "app/release")) {
            assertContains(missing.message.orEmpty(), text)
        }
        val on =
            assertFailsWith<IllegalArgumentException> {
                verify({
                    force(false)
                    profile("prod") { force(true) }
                })
            }
        assertContains(on.message.orEmpty(), "FORCED_ON")
        val inert = assertFailsWith<IllegalArgumentException> { verify(correct, Resolver.DefaultOnly) }
        assertContains(inert.message.orEmpty(), "allowModes for rollout")
        assertFailsWith<IllegalArgumentException> { selectCatalog(listOf(declaration), emptyList(), "prod", profiles, "app", prod.allowed) }
        assertFailsWith<IllegalArgumentException> { prod.allowModes() }
        assertFailsWith<IllegalArgumentException> { prod.allowModes(" ", FlagMode.LOCAL) }
        assertFailsWith<IllegalArgumentException> { prod.allowModes(FlagMode.LOCAL) }
    }

    @Test
    fun reportsJoinByKeyAndIncludeProvenanceRegardlessOfInputOrder() {
        val rollout = declaration.copy(key = "rollout")
        val removed = declaration.copy(key = "a.replaced")
        val added = declaration.copy(key = "z.added")
        val catalog =
            Catalog()
                .apply {
                    "checkout" {
                        local()
                        profile("prod") { force(false) }
                    }
                    "rollout" { remote("a|b\n\"key") }
                }.rows(":catalog")

        fun report(
            profile: String,
            fields: List<FlagSchema>,
        ): String = policyReport("app / build / $profile", fields, selectCatalog(fields, catalog, profile, profiles, "app"))
        val fields = listOf(declaration, rollout, removed)
        val left = report("dev", fields)
        val right = report("prod", listOf(added, rollout, declaration))
        assertEquals(left, report("dev", fields.reversed()))
        val result = comparePolicies(left, right)
        assertEquals(
            listOf("Before", "After", "REMOVED", "CHANGED", "UNCHANGED", "ADDED"),
            result.trim().lines().map { it.substringBefore(' ') },
        )
        for (text in listOf(
            "dynamic()",
            "force(false)",
            "[profile] :catalog/prod",
            "[base] :catalog/base",
            "Checkout.enabled",
            "<missing>",
        )) {
            assertContains(result, text)
        }
        for (bad in listOf("", "garbage", left.replace("featured-policy-1", "unknown"), left.replace("rollout", "checkout"))) {
            val error = assertFailsWith<IllegalArgumentException> { comparePolicies(left, bad) }
            assertContains(error.message.orEmpty(), "Incompatible Featured policy report (after)")
        }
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
