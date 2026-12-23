@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

internal class InspectionRecoveryTest {
    @Test
    fun successfulRefreshWithPublication() = checkRecovery(publish = true, activate = false)

    @Test
    fun successfulRefreshWithoutPublication() = checkRecovery(publish = false, activate = false)

    @Test
    fun activationWithNoChangesRecoversOnlyItsCaller() = checkRecovery(publish = false, activate = true)

    private fun checkRecovery(
        publish: Boolean,
        activate: Boolean,
    ) = runTest {
        val param = generatedParam("limit", 30, remote = "limit")
        val remote =
            object : RemoteConfig {
                override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))

                override suspend fun initialize(): Unit = error("offline")

                override suspend fun refresh(): UpdateResult {
                    if (publish) active.value = activeValues(emptyMap())
                    return UpdateResult.Success
                }

                override suspend fun activate(): UpdateResult = UpdateResult.NoChanges

                override suspend fun fetch(): UpdateResult = UpdateResult.Success
            }
        val session = Featured.create { provider(remote) }
        val peer = Featured.create { provider(remote) }
        val values = session.configValues
        val before = values.snapshot()
        values.observe(param).test {
            val readings = this
            assertEquals(30, awaitItem())
            values.observeInspections(listOf(param)).test {
                assertEquals(CandidateStatus.ERROR, awaitItem().single().candidate)
                assertEquals(UpdateResult.Success, session.fetch())
                testScheduler.runCurrent()
                expectNoEvents()
                if (activate) {
                    assertEquals(UpdateResult.NoChanges, session.activate())
                } else {
                    assertEquals(UpdateResult.Success, session.refresh())
                }
                assertEquals(CandidateStatus.MISSING, awaitItem().single().candidate)
                assertEquals(CandidateStatus.ERROR, before.inspect(param).candidate)
                assertEquals(CandidateStatus.MISSING, values.inspect(param).candidate)
                assertEquals(CandidateStatus.MISSING, values.snapshot().inspect(param).candidate)
                val peerStatus = if (publish) CandidateStatus.MISSING else CandidateStatus.ERROR
                assertEquals(peerStatus, peer.configValues.inspect(param).candidate)
                assertEquals(UpdateResult.NoChanges, session.activate())
                testScheduler.runCurrent()
                expectNoEvents()
                readings.expectNoEvents()
                session.close()
                awaitComplete()
            }
            awaitComplete()
        }
        peer.close()
        assertEquals(0, remote.active.subscriptionCount.value)
    }
}
