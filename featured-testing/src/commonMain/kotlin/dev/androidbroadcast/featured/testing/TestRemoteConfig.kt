package dev.androidbroadcast.featured.testing

import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Full responses. Changing the server never changes active or already staged data. */
public class TestRemoteConfig(
    active: Map<String, String> = emptyMap(),
) : RemoteConfig {
    private val server = MutableStateFlow(active.toMap())
    private var published = server.value
    private val state = MutableStateFlow<RemoteValues>(activeValues(published))
    private var staged: Map<String, String>? = null
    private val failure = MutableStateFlow<Throwable?>(null)
    private val publication = Mutex()
    private val fetches = MutableStateFlow(0)
    private val activations = MutableStateFlow(0)
    private val refreshes = MutableStateFlow(0)

    override val active: StateFlow<RemoteValues> get() = state
    public val fetchCount: Int get() = fetches.value
    public val activateCount: Int get() = activations.value
    public val refreshCount: Int get() = refreshes.value

    public fun respondWith(values: Map<String, String>) {
        server.value = values.toMap()
    }

    public fun failNextRefresh(cause: Throwable) {
        failure.value = cause
    }

    override suspend fun fetch(): UpdateResult =
        publication.withLock {
            fetches.update { it + 1 }
            staged = server.value
            UpdateResult.Success
        }

    override suspend fun activate(): UpdateResult =
        publication.withLock {
            activations.update { it + 1 }
            publish(staged ?: return@withLock UpdateResult.NoChanges)
        }

    override suspend fun refresh(): UpdateResult =
        publication.withLock {
            refreshes.update { it + 1 }
            while (true) {
                val cause = failure.value ?: break
                if (failure.compareAndSet(cause, null)) return@withLock UpdateResult.Failure(cause)
            }
            publish(server.value)
        }

    private fun publish(response: Map<String, String>): UpdateResult {
        staged = null
        if (response == published) return UpdateResult.NoChanges
        published = response
        state.value = activeValues(response)
        return UpdateResult.Success
    }
}
