package dev.androidbroadcast.featured

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

public sealed interface UpdateResult {
    public data object Success : UpdateResult

    public data object NoChanges : UpdateResult

    public data class Failure(
        public val cause: Throwable,
    ) : UpdateResult
}

/** Pending remote keys. A null set invalidates the entire source. Activation remains explicit. */
public data class PendingUpdate(
    public val keys: Set<String>? = null,
)

/** In-memory lookup. Null means missing. Implementations must not perform I/O. */
public fun interface RemoteValues {
    public operator fun get(key: String): String?
}

/** An immutable version, safe to retain even after the provider has closed. */
public fun interface StableValues : RemoteValues

public fun activeValues(values: Map<String, String>): StableValues {
    val copy = values.toMap()
    return StableValues { copy[it] }
}

/**
 * App-owned. Publish a fresh immutable version on every activation, even for an empty map.
 * The in-memory active state is available before initialize(). An initialization failure
 * belongs only to the version present at the start of that attempt. A newer publication,
 * including one during initialization, supersedes it for every session sharing this provider.
 * Without a publication, successful refresh or activation confirms recovery only for its caller.
 */
public interface RemoteConfig {
    public val active: StateFlow<RemoteValues>
    public val updates: Flow<PendingUpdate> get() = unsupported("updates")

    public suspend fun initialize() {}

    public suspend fun refresh(): UpdateResult

    public suspend fun fetch(): UpdateResult = unsupported("fetch")

    public suspend fun activate(): UpdateResult = unsupported("activate")
}

internal fun unsupported(operation: String): Nothing = throw UnsupportedOperationException("Provider does not support $operation")
