package dev.androidbroadcast.featured.testing

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FlagScope
import dev.androidbroadcast.featured.InMemoryConfigValueProvider
import dev.androidbroadcast.featured.RemoteConfigValueProvider

/**
 * A builder scope used to configure initial overrides for [fakeConfigValues].
 *
 * Use [set] to define per-param overrides. The scope is opaque — only [set] is part of the
 * public API.
 */
public class FakeConfigValuesScope internal constructor() {
    private val overrides: MutableList<Pair<ConfigParam<*>, Any>> = mutableListOf()

    /**
     * Sets an initial override value for the given [param].
     *
     * The overridden value will be returned instead of [ConfigParam.defaultValue].
     * REMOTE params are seeded with source REMOTE. LOCAL and ANY receive local overrides.
     * Local values can be changed mid-test via [ConfigValues.override].
     */
    public fun <T : Any> set(
        param: ConfigParam<T>,
        value: T,
    ) {
        overrides.add(param to value)
    }

    internal suspend fun applyTo(
        local: InMemoryConfigValueProvider,
        remote: MutableMap<String, Any>,
    ) {
        @Suppress("UNCHECKED_CAST")
        overrides.forEach { (param, value) ->
            if (param.scope == FlagScope.REMOTE) {
                remote[param.key] = value
            } else {
                local.set(param as ConfigParam<Any>, value)
            }
        }
    }
}

/**
 * Creates a [ConfigValues] suitable for use in unit tests.
 *
 * Initial values for specific params are set via [block]. Unset params fall back to
 * [ConfigParam.defaultValue]. Local overrides can be changed mid-test using [ConfigValues.override],
 * which triggers reactive [ConfigValues.observe] updates.
 *
 * ```kotlin
 * val configValues = fakeConfigValues {
 *     set(NewCheckoutFlag, true)
 *     set(DarkThemeFlag, false)
 * }
 *
 * // Read initial value
 * val value = configValues.getValue(NewCheckoutFlag) // true
 *
 * // Change a local override mid-test
 * configValues.override(NewCheckoutFlag, false)
 * ```
 */
public suspend fun fakeConfigValues(block: FakeConfigValuesScope.() -> Unit = {}): ConfigValues {
    val local = InMemoryConfigValueProvider()
    val remote = mutableMapOf<String, Any>()
    FakeConfigValuesScope().apply(block).applyTo(local, remote)
    return ConfigValues(
        localProvider = local,
        remoteProvider =
            object : RemoteConfigValueProvider {
                override suspend fun fetch(activate: Boolean) = Unit

                override suspend fun <T : Any> get(param: ConfigParam<T>): ConfigValue<T>? {
                    val value = remote[param.key] ?: return null
                    if (!param.valueType.isInstance(value)) return null
                    @Suppress("UNCHECKED_CAST")
                    return ConfigValue(value as T, ConfigValue.Source.REMOTE)
                }
            },
    )
}
