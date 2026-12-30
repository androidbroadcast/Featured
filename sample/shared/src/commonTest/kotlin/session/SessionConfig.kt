package dev.androidbroadcast.featured.sample.session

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

/** Validated complete response for one login. A missing decision reveals the application policy. */
internal data class Decisions(
    val checkout: Boolean?,
    val limit: Int,
)

internal data class StoredSession(
    val login: String,
    val decisions: Decisions,
)

internal interface SessionStore {
    suspend fun read(): StoredSession?

    /** Replace atomically or throw with the previous record intact. */
    suspend fun replace(record: StoredSession)

    /** Delete only a matching record. Throw on failure. Safe to retry. */
    suspend fun remove(login: String)
}

/** The host supplies a unique, durable login ID. Only a restored login reuses an ID. */
internal class SessionConfig(
    application: Map<String, String>,
    restoredLogin: String?,
    private val store: SessionStore,
    private val request: suspend (login: String) -> Decisions,
) : RemoteConfig {
    private val base = application.toMap()
    private val state = MutableStateFlow(activeValues(base))
    override val active = state.asStateFlow()

    private val lock = Mutex()
    private var login = restoredLogin
    private var prepared = false
    private var latest: Any? = null

    override suspend fun initialize() {
        lock.withLock {
            if (prepared) return
            if (login != null) {
                val record = store.read()
                if (record != null && record.login == login) publish(record.decisions)
            }
            prepared = true
        }
    }

    suspend fun start(newLogin: String) {
        lock.withLock {
            check(login == null) { "Reset the previous login first" }
            login = newLogin
            prepared = true
        }
    }

    /** Revoke the login in the host's durable identity store before calling this. */
    suspend fun reset(endedLogin: String) {
        withContext(NonCancellable) {
            lock.withLock {
                if (login == endedLogin) {
                    login = null
                    latest = null
                    prepared = true
                    state.value = activeValues(base)
                }
                // A failed deletion must never put the revoked login back in memory.
                store.remove(endedLogin)
            }
        }
    }

    override suspend fun refresh(): UpdateResult {
        val ticket = Any()
        val owner =
            lock.withLock {
                val current = login ?: return UpdateResult.NoChanges
                latest = ticket
                current
            }
        val response = request(owner)
        return lock.withLock {
            if (latest !== ticket || login != owner) return UpdateResult.NoChanges
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                store.replace(StoredSession(owner, response))
                publish(response)
                prepared = true
            }
            UpdateResult.Success
        }
    }

    private fun publish(response: Decisions) {
        val values = base.toMutableMap()
        values["size"] = response.limit.toString()
        response.checkout?.let { values["checkout_enabled"] = it.toString() }
        state.value = activeValues(values)
    }
}
