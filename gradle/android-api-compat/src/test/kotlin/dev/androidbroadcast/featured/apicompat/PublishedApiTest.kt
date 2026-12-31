package dev.androidbroadcast.featured.apicompat

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PublishedApiTest {
    @Test
    fun compareChangedNewAndRemovedArtifactsWithoutRewritingTheBaseline() {
        val work = Files.createTempDirectory("featured-abi").toFile()
        try {
            val baseline = work.resolve("baseline").apply { mkdir() }
            val output = work.resolve("build").apply { mkdir() }
            baseline.resolve("same.api").writeText("same\n")
            baseline.resolve("changed.api").writeText("before\n")
            baseline.resolve("lost.api").writeText("lost\n")
            baseline.resolve("README.md").writeText("Reference")
            val dumps = mapOf("same" to "same\r\n", "changed" to "after", "added" to "new")
            assertEquals(
                setOf("changed.api", "lost.api", "added.api"),
                comparePublishedApi(baseline, output, dumps),
            )
            assertEquals("after\n", output.resolve("changed.api").readText())
            assertEquals("before\n", baseline.resolve("changed.api").readText())
            assertEquals("lost\n", baseline.resolve("lost.api").readText())
            assertEquals(emptySet(), comparePublishedApi(output, work, dumps))
            assertFailsWith<IllegalStateException> { comparePublishedApi(baseline, output, emptyMap()) }
            assertFailsWith<IllegalStateException> { comparePublishedApi(baseline, output, mapOf("empty" to " ")) }
        } finally {
            work.deleteRecursively()
        }
    }
}
