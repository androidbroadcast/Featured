package dev.androidbroadcast.featured.sample.offline

import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A complete server response. Null means the response omitted the key. */
internal data class Confirmation(
    val checkout: Boolean?,
    val validUntil: Long,
)

internal interface SnapshotStore {
    /** Return null for an empty cache. Throw on unreadable or corrupt data. */
    suspend fun read(): Confirmation?

    /** Atomically replace the previous record, or throw without changing it. */
    suspend fun replace(snapshot: Confirmation)
}

/** One source and context per launch. The host supplies the freshness rule and the I/O. */
internal class OfflineConfig(
    private val store: SnapshotStore,
    private val acceptOnLaunch: (Confirmation) -> Boolean,
    private val request: suspend () -> Confirmation,
) : RemoteConfig {
    private val state = MutableStateFlow(activeValues(emptyMap()))
    override val active = state.asStateFlow()
    private val lock = Mutex()
    private var prepared = false

    override suspend fun initialize() {
        lock.withLock {
            if (prepared) return
            val stored = store.read()
            if (stored != null && acceptOnLaunch(stored)) publish(stored)
            prepared = true
        }
    }

    override suspend fun refresh(): UpdateResult =
        lock.withLock {
            val response = request()
            currentCoroutineContext().ensureActive()
            // Once the atomic write starts, publish its result even if the caller goes away.
            withContext(NonCancellable) {
                store.replace(response)
                publish(response)
                prepared = true
            }
            UpdateResult.Success
        }

    private fun publish(snapshot: Confirmation) {
        val value = snapshot.checkout
        state.value = activeValues(if (value == null) emptyMap() else mapOf("checkout_enabled" to value.toString()))
    }
}
