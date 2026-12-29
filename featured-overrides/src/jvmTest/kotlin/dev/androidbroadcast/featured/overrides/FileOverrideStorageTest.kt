@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class FileOverrideStorageTest {
    @Test
    fun editorUndoSurvivesReopeningTheStore() =
        runTest {
            val dir = Files.createTempDirectory("featured-editor").toFile()
            try {
                val path = dir.resolve("overrides").path
                val flag = generatedParam("flag", true)
                val count = generatedParam("count", 42)
                val group = object : ConfigGroup<Unit>({}, { listOf(flag, count) }) {}

                suspend fun open() = Featured.create { overrides(FeaturedOverrides(FileOverrideStorage(path))) }
                open().use { session ->
                    val editor = OverrideEditor(session.configValues, mapOf("group" to group))
                    assertEquals(OverrideAccess.File, editor.access)
                    editor.apply(editor.preview(mapOf("flag" to "false", "count" to "0")))
                    editor.apply(editor.previewReset("group"))
                    assertEquals(emptyMap(), FileOverrideStorage(path).load())
                    editor.undo()
                }
                open().use {
                    assertEquals(0, it.configValues[count])
                    assertEquals(false, it.configValues[flag])
                }
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun reopenAndClear() =
        runTest {
            val dir = Files.createTempDirectory("featured").toFile()
            try {
                val file = dir.resolve("nested/flags")
                val title = generatedParam("ключ=\n", "fallback")
                val storage = FileOverrideStorage(file.path)

                suspend fun reopen() = Featured.create { overrides(FeaturedOverrides(FileOverrideStorage(file.path))) }
                val first = reopen()
                first.configValues.override(title, "Привет\n=!")
                first.close()
                val second = reopen()
                assertEquals("Привет\n=!", second.configValues[title])
                second.configValues.override(title, "")
                assertEquals("", reopen().configValues[title])
                second.configValues.resetOverride(title)
                assertEquals("fallback", reopen().configValues[title])
                val limit = generatedParam("limit", 20, 40)
                val other = generatedParam("unrelated", true)
                second.configValues.override(title, "qa")
                second.configValues.override(limit, 6)
                second.configValues.override(other, false)
                second.configValues.resetOverrides(listOf(title, limit))
                reopen().use { restored ->
                    assertEquals("fallback", restored.configValues[title])
                    assertEquals(40, restored.configValues[limit])
                    assertEquals(false, restored.configValues[other])
                    restored.configValues.resetOverrides(listOf(other))
                }
                assertEquals(emptyMap(), storage.load())
                storage.set("k", "2")
                storage.clear()
                assertEquals(emptyMap(), storage.load())
                file.writeText("bad\n")
                assertFailsWith<IllegalArgumentException> { reopen() }
            } finally {
                dir.deleteRecursively()
            }
        }
}
