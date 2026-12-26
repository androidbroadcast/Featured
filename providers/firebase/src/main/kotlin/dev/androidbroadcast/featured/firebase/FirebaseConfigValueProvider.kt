package dev.androidbroadcast.featured.firebase

import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Share one adapter for each SDK instance. Only activation and capture share a lock. */
public class FirebaseConfigValueProvider(
    private val remoteConfig: FirebaseRemoteConfig = FirebaseRemoteConfig.getInstance(),
) : RemoteConfig {
    private val publication = Mutex()
    private val data = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
    override val active: StateFlow<RemoteValues> get() = data

    override val updates: Flow<PendingUpdate> =
        flow {
            val listener = PendingChanges()
            val registration = remoteConfig.addOnConfigUpdateListener(listener)
            try {
                for (signal in listener.ready) emit(listener.drain())
            } finally {
                listener.ready.cancel()
                registration.remove()
            }
        }

    override suspend fun initialize() {
        remoteConfig.ensureInitialized().await()
        reloadActive()
    }

    /** Reimport SDK state after a completed, externally coordinated activation. */
    public suspend fun reloadActive(): Unit = publication.withLock { withContext(Dispatchers.IO) { capture() } }

    private fun capture() {
        val values =
            remoteConfig.all
                .filterValues { it.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE }
                .mapValues { it.value.asString() }
        data.value = activeValues(values)
    }

    override suspend fun fetch(): UpdateResult {
        remoteConfig.fetch().await()
        return UpdateResult.Success
    }

    override suspend fun activate(): UpdateResult {
        publication.lock()
        // Cancelling the waiter cannot cancel an SDK activation. Transfer the lock
        // to the completion callback so a reload cannot overtake the SDK write.
        return suspendCancellableCoroutine { waiter ->
            try {
                waiter.context.ensureActive()
                remoteConfig.activate().addOnCompleteListener(Dispatchers.IO.asExecutor()) { task ->
                    val result =
                        runCatching {
                            if (task.isCanceled) throw CancellationException("Firebase activation cancelled")
                            task.exception?.let { throw it }
                            capture()
                            if (task.result) UpdateResult.Success else UpdateResult.NoChanges
                        }
                    publication.unlock()
                    waiter.resumeWith(result)
                }
            } catch (failure: Throwable) {
                publication.unlock()
                throw failure
            }
        }
    }

    override suspend fun refresh(): UpdateResult {
        fetch()
        return activate()
    }
}

private const val MAX_PENDING_KEYS = 256

/** One accumulator per collector. Only the wake-up signal is conflated. */
private class PendingChanges : ConfigUpdateListener {
    val ready = Channel<Unit>(Channel.CONFLATED)
    private var pending: MutableSet<String>? = null

    @Synchronized
    override fun onUpdate(update: ConfigUpdate) {
        val keys = pending ?: mutableSetOf()
        for (key in update.updatedKeys) {
            // One extra entry marks a full invalidation until the collector drains it.
            if (keys.size > MAX_PENDING_KEYS) break
            keys.add(key)
        }
        if (pending == null) {
            pending = keys
            ready.trySend(Unit)
        }
    }

    @Synchronized
    fun drain(): PendingUpdate {
        val keys = checkNotNull(pending)
        pending = null
        return PendingUpdate(keys.takeIf { it.size <= MAX_PENDING_KEYS })
    }

    override fun onError(error: FirebaseRemoteConfigException) {
        ready.close(error)
    }
}
