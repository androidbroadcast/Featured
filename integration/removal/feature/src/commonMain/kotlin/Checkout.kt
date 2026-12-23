package probe

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow

private fun checkout(reader: ConfigReader): String = if (reader.isExpressEnabled()) "FT_EXPRESS_8392" else "FT_STANDARD_6321"

private fun offer(reader: ConfigReader): String = if (reader.isGiftEnabled()) "FT_GIFT_1945" else "FT_REGULAR_2076"

public suspend fun selection(enabled: Boolean): String {
    val remote =
        object : RemoteConfig {
            override val active =
                MutableStateFlow(activeValues(mapOf("express" to enabled.toString(), "gift" to enabled.toString())))

            override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
        }
    return Featured.create { provider(remote) }.use { session ->
        val live = session.configValues
        val route = checkout(live)
        check(route == checkout(live.snapshot()) && route == checkout(live.snapshot(CheckoutFlags)))
        var calls = 0

        fun next(): ConfigReader {
            calls++
            return live
        }
        check(next().isExpressEnabled() == live.isExpressEnabled() && calls == 1)

        fun fail(): ConfigReader = error("receiver")
        check(runCatching { fail().isExpressEnabled() }.exceptionOrNull()?.message == "receiver")
        "$route/${offer(live)}"
    }
}
