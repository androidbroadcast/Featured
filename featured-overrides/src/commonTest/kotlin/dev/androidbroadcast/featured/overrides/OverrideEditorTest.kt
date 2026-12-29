@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import app.cash.turbine.test
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class OverrideEditorTest {
    private val flag = generatedParam("flag", true, remote = "enabled")
    private val number = generatedParam("size", 20, 30, "size")
    private val fixed = generatedParam("fixed", true, fixed = false)
    private val other = generatedParam("other", 0, remote = "size")
    private val title = generatedParam("title", "hello")
    private val large = generatedParam("long", 0L)
    private val fraction = generatedParam("double", 0.0)

    private fun group(vararg params: ConfigParam<*>) = object : ConfigGroup<Unit>({}, { params.toList() }) {}

    private val groups = mapOf("First" to group(flag, number, fixed), "Other" to group(other, title, large, fraction))

    private class Store : OverrideStorage {
        val entries = mutableMapOf("fixed" to "true")
        var fail: String? = null
        var writes = 0

        override suspend fun load(): Map<String, String> = entries

        override suspend fun set(
            key: String,
            value: String,
        ) {
            check(key != fail)
            writes++
            entries[key] = value
        }

        override suspend fun remove(key: String) {
            check(key != fail)
            writes++
            entries.remove(key)
        }

        override suspend fun clear() = entries.clear()
    }

    private val store = Store()
    private val shared = FeaturedOverrides(store)
    private val active = MutableStateFlow<RemoteValues>(activeValues(mapOf("size" to "42", "enabled" to "false")))

    private suspend fun open() =
        Featured.create {
            overrides(shared)
            provider(
                object : RemoteConfig {
                    override val active = this@OverrideEditorTest.active

                    override suspend fun refresh(): UpdateResult = error("No commands")
                },
            )
        }

    @Test
    fun explicitOffAutoAndMaskedPreviewUseCurrentAccount() =
        runTest {
            val session = open()
            val editor = OverrideEditor(session.configValues, groups)
            val peer = open().configValues
            assertEquals(OverrideAccess.Custom, editor.access)
            editor.observeRows().test {
                val first = awaitItem().first()
                assertEquals(OverrideChoice.Auto, first.choice)
                assertEquals("false", first.text)
                assertEquals(Source.REMOTE, first.source)
                editor.select("flag", OverrideChoice.Off)
                val off = awaitItem().first()
                assertEquals(OverrideChoice.Off, off.choice)
                assertEquals(Source.OVERRIDE, off.source)
                assertEquals(CandidateStatus.PRESENT, off.candidate)
                assertEquals(Source.REMOTE, off.automaticSource)
                editor.select("flag", OverrideChoice.Auto)
                assertEquals(Source.REMOTE, awaitItem().first().source)
                editor.select("flag", OverrideChoice.On)
                assertEquals(OverrideChoice.On, awaitItem().first().choice)
                editor.set("size", "6")
                assertEquals("42", awaitItem()[1].automaticText)
                assertEquals(6, peer[number])
                active.value = activeValues(mapOf("size" to "71"))
                val update = awaitItem()[1]
                assertEquals("71", update.automaticText)
                assertEquals("6", update.text)
                assertTrue(update.differsFromDefault && update.editable)
                assertEquals("30", update.defaultText)
                assertEquals(4, store.writes)
                editor.undo()
                assertEquals("71", awaitItem()[1].text)
                assertEquals(71, peer[number])
                assertFalse(editor.canUndo.value)
                session.close()
                awaitComplete()
            }
            assertFailsWith<IllegalStateException> { editor.set("size", "2") }
        }

    @Test
    fun groupPreviewAndUndoPreserveOtherKeysAndDetectAba() =
        runTest {
            val editor = OverrideEditor(open().configValues, groups)
            val peer = open().configValues
            editor.apply(editor.preview(mapOf("other" to "7", "flag" to "false", "size" to "6")))
            val plan = editor.previewReset("First")
            assertEquals(mapOf("flag" to null, "size" to null), plan.entries)
            assertEquals(6, peer[number])
            editor.apply(plan)
            assertEquals(42, peer[number])
            assertEquals(7, peer[other])
            assertEquals("true", store.entries["fixed"])
            peer.override(other, 8)
            editor.undo()
            assertEquals(6, peer[number])
            assertEquals(Source.OVERRIDE, peer.inspect(flag).source)
            assertEquals(8, peer[other])
            assertFailsWith<IllegalStateException> { editor.undo() }
            assertFailsWith<OverrideConflict> { editor.apply(plan) }
            editor.set("size", "9")
            peer.override(number, 10)
            peer.override(number, 9)
            assertFailsWith<OverrideConflict> { editor.undo() }
            assertFalse(editor.canUndo.value)
            assertEquals(9, peer[number])
            val all = editor.previewReset()
            assertFailsWith<IllegalArgumentException> { OverrideEditor(peer, groups).apply(all) }
            editor.apply(all)
            assertEquals(mapOf("fixed" to "true"), store.entries)
        }

    @Test
    fun validatesWholeBatchAndGuardsReadOnlyAndLockedRows() =
        runTest {
            val values = open().configValues
            val editor = OverrideEditor(values, groups)
            val disabled = OverrideEditor(values, groups, false)
            val absent = OverrideEditor(Featured.create().configValues, groups)
            assertEquals(OverrideAccess.Disabled, disabled.access)
            assertEquals(OverrideAccess.NoStore, absent.access)
            for (reader in listOf(disabled, absent)) {
                assertFalse(reader.rows().any { it.editable })
                assertFailsWith<IllegalStateException> { reader.previewReset() }
                assertFailsWith<IllegalStateException> { reader.select("flag", OverrideChoice.On) }
            }
            assertFalse(editor.rows().single { it.key == "fixed" }.editable)
            for ((key, value) in mapOf(
                "flag" to "maybe",
                "size" to "1.5",
                "long" to "9223372036854775808",
                "double" to "NaN",
                "fixed" to "true",
                "absent" to "x",
            )) {
                assertFailsWith<IllegalArgumentException> { editor.preview(mapOf("title" to "ok", key to value)) }
            }
            assertFailsWith<IllegalArgumentException> { editor.select("size", OverrideChoice.On) }
            editor.apply(editor.previewReset())
            assertEquals(0, store.writes)
            val valid = mapOf("flag" to "false", "size" to "0", "long" to Long.MAX_VALUE.toString(), "double" to "-0.5", "title" to "")
            editor.apply(editor.preview(valid))
            assertEquals(valid, store.entries - "fixed")
            assertEquals(listOf("Boolean", "Int", "Boolean", "Int", "String", "Long", "Double"), editor.rows().map { it.type })
        }

    @Test
    fun reconcilesPartialPersistenceAndKeepsSelectionOnFailure() =
        runTest {
            val editor = OverrideEditor(open().configValues, groups)
            val peer = open().configValues
            store.fail = "size"
            val error =
                assertFailsWith<OverrideWriteFailure> {
                    editor.apply(editor.preview(mapOf("flag" to "false", "size" to "6", "title" to "x")))
                }
            assertEquals(setOf("flag"), error.appliedKeys)
            assertEquals(Source.OVERRIDE, peer.inspect(flag).source)
            assertEquals(42, peer[number])
            assertEquals("hello", peer[title])
            store.fail = null
            editor.set("size", "6")
            store.fail = "size"
            assertFailsWith<OverrideWriteFailure> { editor.set("size", "9") }
            assertEquals(6, peer[number])
            assertTrue(editor.canUndo.value)
            val failedReset = assertFailsWith<OverrideWriteFailure> { editor.apply(editor.previewReset("First")) }
            assertEquals(setOf("flag"), failedReset.appliedKeys)
            assertFalse(editor.canUndo.value)
            assertEquals(6, peer[number])
            assertEquals(Source.REMOTE, peer.inspect(flag).source)
        }
}
