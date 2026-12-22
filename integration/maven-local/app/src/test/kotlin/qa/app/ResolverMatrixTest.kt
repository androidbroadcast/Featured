package qa.app

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import qa.rules.PolicyFlags
import qa.rules.PolicyFlagsSnapshot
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
    private val params =
        listOf(
            PolicyFlags.offStandard,
            PolicyFlags.offDefaultOnly,
            PolicyFlags.offRemoteRequired,
            PolicyFlags.offAllOf,
            PolicyFlags.offAnyOf,
            PolicyFlags.onStandard,
            PolicyFlags.onDefaultOnly,
            PolicyFlags.onRemoteRequired,
            PolicyFlags.onAllOf,
            PolicyFlags.onAnyOf,
        )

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

    private fun PolicyFlagsSnapshot.fields() =
        listOf(
            offStandard,
            offDefaultOnly,
            offRemoteRequired,
            offAllOf,
            offAnyOf,
            onStandard,
            onDefaultOnly,
            onRemoteRequired,
            onAllOf,
            onAnyOf,
        )

    @Test
    fun generatedReadersMatchBothDefaultsAndEveryPolicy() =
        runBlocking {
            val remote = TestRemoteConfig()
            val session = Featured.create { provider(remote) }
            val values = session.configValues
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
                assertEquals(expected, group.fields())
                assertEquals(expected, params.map { values[it] })
                assertEquals(expected, params.map { values.inspect(it).value })
                assertEquals(params.map { values.inspect(it) }, params.map { all.inspect(it) })
                assertEquals(params.map { values.inspect(it) }, params.map { group.inspect(it) })
            }
            session.close()
            assertEquals("0000011001".map { it == '1' }, before.fields())
        }
}
