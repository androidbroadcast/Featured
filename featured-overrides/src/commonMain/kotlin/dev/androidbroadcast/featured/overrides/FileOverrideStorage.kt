package dev.androidbroadcast.featured.overrides

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath

/** Pass an absolute path in the application's private directory. Single-process writer. */
public class FileOverrideStorage(
    path: String,
) : OverrideStorage {
    private val file = path.toPath().also { require(it.isAbsolute && it.parent != null) }
    private val fs = systemFiles

    override suspend fun load(): Map<String, String> =
        withContext(Dispatchers.IO) {
            if (!fs.exists(file)) return@withContext emptyMap()
            fs.read(file) {
                buildMap {
                    while (!exhausted()) {
                        val line = readUtf8LineStrict()
                        val split = line.indexOf('=')
                        require(split > 0) { "Invalid Featured override file" }
                        val key = line.substring(0, split).hexToByteArray().decodeToString(throwOnInvalidSequence = true)
                        val value = line.substring(split + 1).hexToByteArray().decodeToString(throwOnInvalidSequence = true)
                        put(key, value)
                    }
                }
            }
        }

    override suspend fun set(
        key: String,
        value: String,
    ): Unit = store(load() + (key to value))

    override suspend fun remove(key: String): Unit = store(load() - key)

    override suspend fun clear(): Unit = store(emptyMap())

    internal suspend fun store(entries: Map<String, String>): Unit =
        withContext(Dispatchers.IO) {
            val parent = checkNotNull(file.parent)
            fs.createDirectories(parent)
            val pending = parent / (file.name + ".pending")
            fs.write(pending) {
                for ((key, value) in entries) {
                    writeUtf8(key.encodeToByteArray().toHexString())
                    writeUtf8("=")
                    writeUtf8(value.encodeToByteArray().toHexString())
                    writeUtf8("\n")
                }
            }
            fs.atomicMove(pending, file)
        }
}

internal expect val systemFiles: FileSystem
