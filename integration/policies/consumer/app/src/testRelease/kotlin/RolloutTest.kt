package probe.app

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.StableValues
import dev.androidbroadcast.featured.UpdateResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import probe.rollout.canUseRollout
import probe.rollout.rolloutWithResolver

class RolloutTest {
    private val supported = BuildConfig.FLAVOR != "alpha"

    @Test
    fun onlyExplicitServerConfirmationCanEnableTheFeature() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            var reply: SdkDecision? = null
            val remote =
                ExplicitRemote {
                    started.complete(Unit)
                    resume.await()
                    checkNotNull(reply) { "Offline" }
                }
            val initializing = CompletableDeferred<Unit>()
            val ready = CompletableDeferred<Unit>()
            val delayed =
                object : RemoteConfig by remote {
                    override suspend fun initialize() {
                        initializing.complete(Unit)
                        ready.await()
                    }
                }
            val opening = async { Featured.create { provider(delayed) } }
            initializing.await()
            check(!opening.isCompleted)
            Featured.create().use { bootstrap ->
                check(!bootstrap.configValues.canUseRollout())
                check(!bootstrap.configValues.rolloutWithResolver())
            }
            ready.complete(Unit)
            opening.await().use { session ->
                val live = session.configValues

                fun assertGate(positive: Boolean) {
                    assertEquals(supported && positive, live.canUseRollout())
                    assertEquals(supported && positive, live.rolloutWithResolver())
                }

                assertGate(false)
                val first = async { session.refresh() }
                started.await()
                assertGate(false)
                resume.complete(Unit)
                check(first.await() is UpdateResult.Failure)
                assertGate(false)
                for (response in listOf(
                    SdkDecision(true, Origin.ABSENT),
                    SdkDecision(true, Origin.SDK_DEFAULT),
                    SdkDecision(false, Origin.SERVER),
                    SdkDecision(true, Origin.SERVER),
                    SdkDecision(false, Origin.SERVER),
                    SdkDecision(true, Origin.SERVER),
                    SdkDecision(true, Origin.ABSENT),
                )) {
                    reply = response
                    assertEquals(UpdateResult.Success, session.refresh())
                    val positive = response.origin == Origin.SERVER && response.value
                    assertGate(positive)
                    if (positive) {
                        reply = null
                        check(session.refresh() is UpdateResult.Failure)
                        assertGate(true)
                    }
                }
            }
        }

    @Test
    fun disabledBuildSkipsTheRemoteRead() =
        runBlocking {
            var reads = 0
            val remote =
                object : RemoteConfig {
                    override val active =
                        MutableStateFlow(
                            StableValues { key ->
                                check(key == "rollout")
                                reads++
                                "true"
                            },
                        )

                    override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
                }
            Featured.create { provider(remote) }.use { session ->
                assertEquals(supported, session.configValues.canUseRollout())
                assertEquals(if (supported) 1 else 0, reads)
                reads = 0
                assertEquals(supported, session.configValues.rolloutWithResolver())
                assertEquals(1, reads)
            }
        }

    @Test
    fun releaseCallSiteRetainsTheDynamicDecision() =
        runBlocking {
            assertEquals("FT_PREVIOUS_1749", rolloutLabel(null))
            assertEquals("FT_PREVIOUS_1749", rolloutLabel(false))
            assertEquals(if (supported) "FT_ROLLOUT_9926" else "FT_PREVIOUS_1749", rolloutLabel(true))
        }
}
