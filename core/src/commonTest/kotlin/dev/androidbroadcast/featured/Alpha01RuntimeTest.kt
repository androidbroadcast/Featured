@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

// Also compiled against the published alpha01 API. Keep newer contracts in RuntimeTest.
internal class Alpha01RuntimeTest {
    @Test
    fun newActiveVersionSupersedesFailedInitializationAcrossSessions() =
        runTest {
            val offline = IllegalStateException("offline")
            val limit = generatedParam("limit", 20, 40, "size")
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
                    var startup: Throwable? = offline
                    var respond = false

                    override suspend fun initialize() {
                        startup?.let { throw it }
                    }

                    override suspend fun refresh(): UpdateResult {
                        if (!respond) return UpdateResult.Failure(offline)
                        active.value = activeValues(emptyMap())
                        return UpdateResult.Success
                    }
                }
            val first = Featured.create { provider(remote) }
            val before = first.configValues.snapshot()
            remote.startup = null
            val peer = Featured.create { provider(remote) }
            val failed = ConfigValue(40, Source.DEFAULT, CandidateStatus.ERROR)
            val missing = ConfigValue(40, Source.DEFAULT, CandidateStatus.MISSING)

            assertEquals(UpdateResult.Failure(offline), peer.refresh())
            assertEquals(failed, first.configValues.inspect(limit))
            remote.respond = true
            first.configValues.observe(limit).test {
                assertEquals(40, awaitItem())
                assertEquals(UpdateResult.Success, peer.refresh())
                assertEquals(missing, peer.configValues.inspect(limit))
                assertEquals(missing, first.configValues.inspect(limit))
                testScheduler.runCurrent()
                expectNoEvents()
                remote.active.value = activeValues(mapOf("size" to "42"))
                assertEquals(42, awaitItem())
                val inserted = first.configValues.snapshot()
                peer.close()
                remote.active.value = activeValues(emptyMap())
                assertEquals(40, awaitItem())
                assertEquals(missing, first.configValues.inspect(limit))
                assertEquals(ConfigValue(42, Source.REMOTE, CandidateStatus.PRESENT), inserted.inspect(limit))
                first.close()
                awaitComplete()
            }
            assertSame(offline, first.initializationError)
            assertNull(peer.initializationError)
            assertEquals(failed, before.inspect(limit))
        }
}
