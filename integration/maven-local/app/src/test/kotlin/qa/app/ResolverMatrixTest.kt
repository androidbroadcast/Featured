package qa.app

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.parameters
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import qa.rules.PolicyFlags
import qa.rules.isOffAllOfEnabled
import qa.rules.isOffAnyOfEnabled
import qa.rules.isOffDefaultOnlyEnabled
import qa.rules.isOffRemoteRequiredEnabled
import qa.rules.isOffStandardEnabled
import qa.rules.isOnAllOfEnabled
import qa.rules.isOnAnyOfEnabled
import qa.rules.isOnDefaultOnlyEnabled
import qa.rules.isOnRemoteRequiredEnabled
import qa.rules.isOnStandardEnabled

class ResolverMatrixTest {
    private fun ConfigReader.readAll() =
        listOf(
            isOffStandardEnabled(),
            isOffDefaultOnlyEnabled(),
            isOffRemoteRequiredEnabled(),
            isOffAllOfEnabled(),
            isOffAnyOfEnabled(),
            isOnStandardEnabled(),
            isOnDefaultOnlyEnabled(),
            isOnRemoteRequiredEnabled(),
            isOnAllOfEnabled(),
            isOnAnyOfEnabled(),
        )

    @Test
    @OptIn(FeaturedInternalApi::class)
    fun generatedReadersMatchBothDefaultsAndEveryPolicy() =
        runBlocking {
            val remote = TestRemoteConfig()
            val session = Featured.create { provider(remote) }
            val values = session.configValues
            val fields = PolicyFlags.parameters()
            val before = values.snapshot(PolicyFlags)
            val rows = listOf(null to "0000011001", "invalid" to "0000011001", "false" to "0000001001", "true" to "1010111111")
            for ((input, row) in rows) {
                remote.respondWith(input?.let { mapOf("enabled" to it) }.orEmpty())
                session.refresh()
                val expected = row.map { it == '1' }
                val all = values.snapshot()
                val group = values.snapshot(PolicyFlags)
                assertEquals(expected, values.readAll())
                assertEquals(expected, all.readAll())
                assertEquals(expected, group.readAll())
                // Only the inspector bridge can compare descriptors with the public getters.
                val diagnostics = values.inspectAll(fields)
                assertEquals(expected, diagnostics.map { it.value })
                assertEquals(diagnostics, fields.map { all.inspect(it) })
                assertEquals(diagnostics, fields.map { group.inspect(it) })
            }
            session.close()
            assertEquals("0000011001".map { it == '1' }, before.readAll())
        }
}
