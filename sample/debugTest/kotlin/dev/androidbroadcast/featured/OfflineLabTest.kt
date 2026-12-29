package dev.androidbroadcast.featured

import dev.androidbroadcast.featured.sample.checkout.CheckoutFlags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineLabTest {
    @Test
    fun accountsHaveIndependentFailureAndRecoverySequences() =
        runBlocking {
            val providers = List(2) { OfflineProvider(Scenario.Recovery) }
            val sessions = providers.map { remote -> Featured.create { provider(remote) } }
            for (index in sessions.indices) {
                val session = sessions[index]
                val provider = providers[index]
                assertEquals(0, provider.calls)

                fun reading() = session.configValues.inspect(CheckoutFlags.maxItems)
                assertEquals(ConfigValue(42, Source.REMOTE, CandidateStatus.PRESENT), reading())
                assertTrue(session.refresh() is UpdateResult.Failure)
                assertEquals(ConfigValue(42, Source.REMOTE, CandidateStatus.PRESENT), reading())
                assertEquals(1, provider.calls)
                assertEquals(UpdateResult.Success, session.refresh())
                assertEquals(ConfigValue(70, Source.REMOTE, CandidateStatus.PRESENT), reading())
                assertEquals(2, provider.calls)
                session.close()
            }
        }

    @Test
    fun startupMissingInvalidAndStagingAreDeterministic() =
        runBlocking {
            for ((scenario, status) in mapOf(
                Scenario.Startup to CandidateStatus.ERROR,
                Scenario.Missing to CandidateStatus.MISSING,
                Scenario.Invalid to CandidateStatus.INVALID,
            )) {
                val remote = OfflineProvider(scenario)
                Featured.create { provider(remote) }.use { session ->
                    if (scenario == Scenario.Startup) assertNotNull(session.initializationError)
                    assertEquals(status, session.configValues.inspect(CheckoutFlags.maxItems).candidate)
                    assertEquals(0, remote.calls)
                    session.refresh()
                    assertEquals(70, session.configValues[CheckoutFlags.maxItems])
                }
            }
            val remote = OfflineProvider(Scenario.Staged)
            Featured.create { provider(remote) }.use { session ->
                assertEquals(PendingUpdate(null), remote.notifications.value)
                assertEquals(UpdateResult.NoChanges, session.activate())
                assertEquals(UpdateResult.Success, session.fetch())
                assertEquals(42, session.configValues[CheckoutFlags.maxItems])
                assertEquals(UpdateResult.Success, session.activate())
                assertEquals(70, session.configValues[CheckoutFlags.maxItems])
                assertNull(remote.notifications.value)
                assertEquals(3, remote.calls)
            }
        }
}
