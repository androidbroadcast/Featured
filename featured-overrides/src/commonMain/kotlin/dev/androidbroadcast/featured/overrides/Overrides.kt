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
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmSynthetic
import kotlin.native.HiddenFromObjC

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

    val fileBacked: Boolean get() = storage is FileOverrideStorage

    // A fresh revision per transaction catches even an edit followed by the same value.
    private val revisions = mutableMapOf<String, Any>()

    private fun publish(
        entries: Map<String, String>,
        touched: Set<String> = emptySet(),
        revision: Any = Any(),
    ) {
        current = entries
        touched.forEach { revisions[it] = revision }
        state.value = Layer(entries)
    }

    suspend fun write(
        key: String,
        value: String?,
    ) {
        lock.withLock {
            commit(mapOf(key to value), batch = false, editor = false)
        }
    }

    suspend fun reset(keys: Set<String>) {
        lock.withLock {
            val present = keys.filter { it in checkNotNull(current) }
            if (present.isNotEmpty()) commit(present.associateWith { null }, batch = true, editor = false)
        }
    }

    suspend fun edit(
        values: ConfigValues,
        changes: Map<String, String?>,
        expected: Layer? = null,
        revision: Any? = null,
    ): Undo =
        lock.withLock {
            values.requireOpen()
            if (expected != null && state.value !== expected) throw OverrideConflict()
            if (revision != null && changes.keys.any { revisions[it] !== revision }) throw OverrideConflict()
            commit(changes, batch = true, editor = true)
        }

    private suspend fun commit(
        changes: Map<String, String?>,
        batch: Boolean,
        editor: Boolean,
    ): Undo {
        val before = checkNotNull(current)
        val restore = changes.keys.associateWith { before[it] }
        val after = before.toMutableMap()
        val revision = Any()
        val completed = mutableSetOf<String>()
        // A custom storage operation is atomic per key. A file can replace the whole map at once.
        return withContext(NonCancellable) {
            try {
                for ((key, value) in changes) {
                    if (value == null) after.remove(key) else after[key] = value
                }
                when {
                    batch && after.isEmpty() -> storage.clear()

                    storage is FileOverrideStorage -> storage.store(after)

                    else -> for ((key, value) in changes) {
                        if (value == null) storage.remove(key) else storage.set(key, value)
                        completed.add(key)
                    }
                }
            } catch (failure: Throwable) {
                if (completed.isNotEmpty()) {
                    val persisted = before.toMutableMap()
                    for (key in completed) {
                        val value = changes[key]
                        if (value == null) persisted.remove(key) else persisted[key] = value
                    }
                    publish(persisted, completed, revision)
                }
                if (!editor || failure is kotlinx.coroutines.CancellationException || failure !is Exception) throw failure
                throw OverrideWriteFailure(completed.toSet(), failure)
            }
            publish(after, changes.keys, revision)
            Undo(restore, revision)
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

/** Reset all active overrides in the inspector's catalog, preserving unrelated storage entries. */
@OptIn(ExperimentalObjCRefinement::class)
@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
public suspend fun ConfigValues.resetOverrides(params: Collection<ConfigParam<*>>) {
    val keys =
        params.mapTo(mutableSetOf()) { param ->
            param.requireMutable()
            param.key
        }
    coordinator().reset(keys)
}
