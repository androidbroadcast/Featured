package dev.androidbroadcast.featured.overrides

import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals

internal class FileOverrideStorageIosTest {
    @Test
    fun reopenAfterAtomicReplacement() =
        runTest {
            val root = NSTemporaryDirectory().toPath() / NSUUID().UUIDString
            val path = (root / "nested" / "flags").toString()
            try {
                val first = FileOverrideStorage(path)
                assertEquals(emptyMap(), first.load())
                first.set("a", "1")
                first.set("ключ=\n", "Привет\n=!")
                first.set("a", "")
                val next = FileOverrideStorage(path)
                assertEquals(mapOf("a" to "", "ключ=\n" to "Привет\n=!"), next.load())
                next.remove("a")
                assertEquals(mapOf("ключ=\n" to "Привет\n=!"), first.load())
                next.clear()
                assertEquals(emptyMap(), FileOverrideStorage(path).load())
            } finally {
                systemFiles.deleteRecursively(root, mustExist = false)
            }
        }
}
