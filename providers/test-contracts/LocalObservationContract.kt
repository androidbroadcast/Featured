package dev.androidbroadcast.featured.contracts

import app.cash.turbine.test
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.LocalConfigValueProvider
import kotlin.test.assertEquals

internal suspend fun assertClearUpdatesObserver(provider: LocalConfigValueProvider) {
    val param = ConfigParam("observed", "default")
    provider.set(param, "first")
    provider.observe(param).test {
        assertEquals(ConfigValue("first", ConfigValue.Source.LOCAL), awaitItem())
        provider.set(ConfigParam("unrelated", 0), 1)
        provider.clear()
        assertEquals(ConfigValue("default", ConfigValue.Source.DEFAULT), awaitItem())
        provider.set(param, "second")
        assertEquals(ConfigValue("second", ConfigValue.Source.LOCAL), awaitItem())
        cancelAndIgnoreRemainingEvents()
    }
}
