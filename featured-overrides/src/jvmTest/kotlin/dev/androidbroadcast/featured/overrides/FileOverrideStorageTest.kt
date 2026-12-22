@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.generatedParam
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class FileOverrideStorageTest {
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
