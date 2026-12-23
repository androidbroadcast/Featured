@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.testing

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Layer
import dev.androidbroadcast.featured.LayerBinding
import dev.androidbroadcast.featured.parameter
import dev.androidbroadcast.featured.requireMutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

public interface TestValuesBuilder {
    public fun set(
        flag: FeatureFlag,
        value: Boolean,
    )

    public fun <T : Any> set(
        param: ConfigParam<T>,
        value: T,
    )
}

public interface TestSessionBuilder : TestValuesBuilder {
    public fun remote(configure: MutableMap<String, String>.() -> Unit)
}

private class Seeds : TestSessionBuilder {
    val entries = mutableMapOf<String, String>()
    val active = mutableMapOf<String, String>()

    // Keep unwrapping private. A default interface method could forward the descriptor to a custom builder.
    override fun set(
        flag: FeatureFlag,
        value: Boolean,
    ): Unit = set(flag.parameter(), value)

    override fun <T : Any> set(
        param: ConfigParam<T>,
        value: T,
    ) {
        param.requireMutable()
        require(value !is Double || value.isFinite()) { "Invalid Double for ${param.key}" }
        entries[param.key] = value.toString()
    }

    override fun remote(configure: MutableMap<String, String>.() -> Unit) {
        active.configure()
    }
}

private class Memory(
    entries: Map<String, String>,
) : LayerBinding {
    private val lock = Mutex()
    private val seeds = Seeds().also { it.entries.putAll(entries) }
    override val state = MutableStateFlow(Layer(entries))

    override suspend fun prepare() {}

    suspend fun change(block: Seeds.() -> Unit) {
        lock.withLock {
            seeds.block()
            state.value = Layer(seeds.entries)
        }
    }
}

public fun testConfigValues(configure: TestValuesBuilder.() -> Unit = {}): ConfigValues =
    ConfigValues.isolated(Memory(Seeds().apply(configure).entries))

public class TestSession private constructor(
    public val featured: Featured,
    public val remote: TestRemoteConfig,
    private val memory: Memory,
) : AutoCloseable {
    public suspend fun set(
        flag: FeatureFlag,
        value: Boolean,
    ): Unit = set(flag.parameter(), value)

    public suspend fun reset(flag: FeatureFlag): Unit = reset(flag.parameter())

    public suspend fun <T : Any> set(
        param: ConfigParam<T>,
        value: T,
    ): Unit = memory.change { set(param, value) }

    public suspend fun reset(param: ConfigParam<*>): Unit =
        memory.change {
            param.requireMutable()
            entries.remove(param.key)
        }

    override fun close(): Unit = featured.close()

    public companion object {
        public suspend fun create(configure: TestSessionBuilder.() -> Unit = {}): TestSession {
            val seeds = Seeds().apply(configure)
            val remote = TestRemoteConfig(seeds.active)
            val memory = Memory(seeds.entries)
            val featured =
                Featured.create {
                    provider(remote)
                    bind(memory)
                }
            return TestSession(featured, remote, memory)
        }
    }
}
