@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideEditor
import dev.androidbroadcast.featured.overrides.OverrideWriteFailure
import dev.androidbroadcast.featured.overrides.overrides
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class PresetTest {
    private val groups =
        mapOf(
            "Checkout" to
                groupOf(
                    generatedParam("boolean", true),
                    generatedParam("int", 1),
                    generatedParam("long", 0L),
                    generatedParam("double", 0.0),
                    generatedParam("empty", "initial"),
                    generatedParam("text", ""),
                    generatedParam("fixed", true, fixed = true),
                ),
        )
    private val flags = inspectorFlags(groups)
    private val original =
        mapOf(
            "boolean" to "false",
            "int" to "0",
            "long" to Long.MIN_VALUE.toString(),
            "double" to "-0.5",
            "empty" to "",
            "text" to "SENTINEL · Привет\n\"|",
        )

    @Test
    fun roundTripAcrossSessionsRequiresPreviewAndKeepsUnrelatedOverrides() =
        runTest {
            val sender = Featured.create { overrides(FeaturedOverrides(MemoryStore())) }.configValues
            val editor = OverrideEditor(sender, groups)
            editor.apply(editor.preview(original))
            val preset = Preset.capture(sender.present(flags))
            val library = PresetLibrary()
            library.save("Original", preset)
            library.rename("Original", "Checkout")
            assertFailsWith<IllegalArgumentException> { library.save(" Checkout ", preset) }
            val payload =
                library.entries.value
                    .getValue("Checkout")
                    .json()
            assertTrue("SENTINEL" in payload)
            assertFalse("SENTINEL" in preset.reviewed(ReportPolicy(allowValues = setOf("boolean"))).json())
            assertTrue(preset.reviewed(ReportPolicy()).entries.isEmpty())
            assertFalse("Checkout" in payload)
            library.delete("Checkout")
            assertTrue(library.entries.value.isEmpty())
            val store = MemoryStore().apply { entries["unrelated"] = "untouched" }
            val receiver = Featured.create { overrides(FeaturedOverrides(store)) }.configValues
            val target = OverrideEditor(receiver, groups)
            val rows = receiver.present(flags)
            val imported = Preset.decode(payload)
            val plan = imported.preview(rows, target)
            assertEquals(0, store.writes)
            assertEquals(original, plan.entries)
            assertFailsWith<IllegalStateException> { imported.preview(rows, OverrideEditor(receiver, groups, false)) }
            target.apply(plan)
            assertEquals(original + ("unrelated" to "untouched"), store.entries)
            assertEquals(payload, Preset.capture(receiver.present(flags)).json())
        }

    @Test
    fun allTargetsReadAndWriteTheSameVersionOnePayload() =
        runTest {
            val golden =
                """[1,[["boolean","Boolean","false"],["double","Double","-0.5"],["empty","String",""],""" +
                    """["int","Int","0"],["long","Long","-9223372036854775808"],["text","String","SENTINEL · Привет\n\"|"]]]"""
            val session = Featured.create { overrides(FeaturedOverrides(MemoryStore())) }
            val editor = OverrideEditor(session.configValues, groups)
            val imported = Preset.decode(golden)
            editor.apply(imported.preview(session.configValues.present(flags), editor))
            assertEquals(golden, Preset.capture(session.configValues.present(flags)).json())
            session.close()
        }

    @Test
    fun rejectsStaleSchemaDuplicatesLockedAndMalformedValuesBeforeAnyWrite() =
        runTest {
            val store = MemoryStore()
            val session = Featured.create { overrides(FeaturedOverrides(store)) }
            val editor = OverrideEditor(session.configValues, groups)
            val rows = session.configValues.present(flags)
            val malformed =
                listOf(
                    "SENTINEL",
                    "[1,[]]",
                    "[2,[]]",
                    "[1,{}]",
                    """[1,[["int","Int",0]]]""",
                    """[1,[["int","Int","0"],["int","Int","1"]]]""",
                    """[1,[["unknown","Boolean","false"]]]""",
                    """[1,[["int","Long","0"]]]""",
                    """[1,[["long","Long","9223372036854775808"]]]""",
                    """[1,[["double","Double","Infinity"]]]""",
                    """[1,[["double","Double","0x1.0p0"]]]""",
                    """[1,[["double","Double","1.5D"]]]""",
                    """[1,[["text","String","${"й".repeat(132000)}"]]]""",
                    """[1,[["fixed","Boolean","false"]]]""",
                    """[1,[["boolean","Boolean","0"]]]""",
                )
            for (text in malformed) {
                val failure = assertFailsWith<IllegalArgumentException> { Preset.decode(text).preview(rows, editor) }
                assertFalse("SENTINEL" in failure.message.orEmpty())
            }
            assertEquals(0, store.writes)
            val input = """[1,[["boolean","Boolean","false"],["int","Int","0"]]]"""
            val host = InspectorHost(session, incomingPreset = input)
            val plan = Preset.decode(checkNotNull(host.incomingPreset)).preview(rows, editor)
            assertEquals(0, store.writes)
            store.fail = "int"
            val error = assertFailsWith<OverrideWriteFailure> { editor.apply(plan) }
            assertEquals(setOf("boolean"), error.appliedKeys)
            assertEquals(mapOf("boolean" to "false"), store.entries)
        }
}
