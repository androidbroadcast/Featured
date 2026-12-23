@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.overrides

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.FeaturedBuilder
import dev.androidbroadcast.featured.FeaturedInternalApi
import dev.androidbroadcast.featured.Layer
import dev.androidbroadcast.featured.LayerBinding
import dev.androidbroadcast.featured.parameter
import dev.androidbroadcast.featured.requireMutable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

public interface OverrideStorage {
    public suspend fun load(): Map<String, String>

    public suspend fun set(
        key: String,
        value: String,
    )

    public suspend fun remove(key: String)

    public suspend fun clear()
}

/** One application-scoped instance per store, shared by every account. */
public class FeaturedOverrides(
    storage: OverrideStorage,
) {
    internal val coordinator: Coordinator = Coordinator(storage)
}

public fun FeaturedBuilder.overrides(overrides: FeaturedOverrides): Unit = bind(overrides.coordinator)

internal class Coordinator(
    private val storage: OverrideStorage,
) : LayerBinding {
    private val lock = Mutex()
    private var current: Map<String, String>? = null
    override val state = MutableStateFlow(Layer(emptyMap()))

    override suspend fun prepare() {
        lock.withLock {
            if (current == null) publish(storage.load().toMap())
        }
    }

    private fun publish(entries: Map<String, String>) {
        current = entries
        state.value = Layer(entries)
    }

    suspend fun write(
        key: String,
        value: String?,
    ) {
        lock.withLock {
            val previous = checkNotNull(current)
            // Once persistence starts, finish both halves even if the caller goes away.
            withContext(NonCancellable) {
                if (value == null) {
                    storage.remove(key)
                    publish(previous - key)
                } else {
                    storage.set(key, value)
                    publish(previous + (key to value))
                }
            }
        }
    }
}

private fun ConfigValues.coordinator(): Coordinator =
    binding as? Coordinator ?: error("Install a shared FeaturedOverrides with overrides(...) first")

@FeaturedInternalApi
public val ConfigValues.canOverride: Boolean
    get() = binding is Coordinator

public suspend fun ConfigValues.override(
    flag: FeatureFlag,
    value: Boolean,
): Unit = override(flag.parameter(), value)

public suspend fun ConfigValues.resetOverride(flag: FeatureFlag): Unit = resetOverride(flag.parameter())

public suspend fun <T : Any> ConfigValues.override(
    param: ConfigParam<T>,
    value: T,
) {
    param.requireMutable()
    require(value !is Double || value.isFinite()) { "Invalid Double for ${param.key}" }
    coordinator().write(param.key, value.toString())
}

public suspend fun ConfigValues.resetOverride(param: ConfigParam<*>) {
    param.requireMutable()
    coordinator().write(param.key, null)
}
