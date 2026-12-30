package probe.app

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import probe.rollout.canUseRollout

internal enum class Origin { SERVER, SDK_DEFAULT, ABSENT }

internal data class SdkDecision(
    val value: Boolean,
    val origin: Origin,
)

/** One context, full replacements, no confirmation persisted across launches. */
internal class ExplicitRemote(
    private val request: suspend () -> SdkDecision,
) : RemoteConfig {
    private val state = MutableStateFlow(activeValues(emptyMap()))
    override val active = state.asStateFlow()

    override suspend fun refresh(): UpdateResult {
        val response = request()
        val accepted = response.origin == Origin.SERVER
        state.value = activeValues(if (accepted) mapOf("rollout" to response.value.toString()) else emptyMap())
        return UpdateResult.Success
    }
}

private fun preview(): String = "FT_ROLLOUT_9926"

internal suspend fun rolloutLabel(server: Boolean?): String {
    val remote =
        ExplicitRemote {
            if (server == null) SdkDecision(true, Origin.SDK_DEFAULT) else SdkDecision(server, Origin.SERVER)
        }
    return Featured.create { provider(remote) }.use { session ->
        session.refresh()
        if (session.configValues.canUseRollout()) preview() else "FT_PREVIOUS_1749"
    }
}
