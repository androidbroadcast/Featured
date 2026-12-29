package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.PendingUpdate
import dev.androidbroadcast.featured.UpdateResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource

public enum class InspectorCommand { Refresh, Fetch, Activate }

public enum class ReportField { Key, Group, Type, Build, Source, Policy, Candidate, Explanation }

/** Values are omitted unless the host explicitly allows their application key. */
public class ReportPolicy(
    fields: Set<ReportField> = ReportField.entries.toSet(),
    allowValues: Set<String> = emptySet(),
) {
    internal val fields = fields.toSet()
    internal val safe = allowValues.toSet()
}

/**
 * Optional QA capabilities. Pass an already observed [pending] state rather than a cold SDK flow.
 * Supply only supported commands authorized for [session]. They are never probed on open.
 */
public class InspectorHost(
    public val session: Featured? = null,
    public val providerName: String? = null,
    commands: Set<InspectorCommand> = emptySet(),
    public val pending: StateFlow<PendingUpdate?>? = null,
    public val historyLimit: Int = 0,
    public val reports: ReportPolicy = ReportPolicy(),
    public val preferences: InspectorPreferences = InspectorPreferences(),
    /** A host may pass a scanned or linked payload for review. It can never trigger a write. */
    public val incomingPreset: String? = null,
) {
    internal val commands = commands.toSet()

    init {
        require(historyLimit in 0..10_000) { "Choose a history size between 0 and 10000" }
        require(session != null || commands.isEmpty()) { "Commands require the selected Featured session" }
    }
}

/** Keep across panel instances to retain local presets and key-only favorites. */
public class InspectorPreferences(
    favoriteKeys: Set<String> = emptySet(),
    private val onFavoritesChanged: (Set<String>) -> Unit = {},
) {
    private val favorites = MutableStateFlow(favoriteKeys.toSet())
    public val favoriteKeys: StateFlow<Set<String>> = favorites.asStateFlow()
    internal val presets = PresetLibrary()

    internal fun pin(key: String) {
        val old = favorites.value
        val next = if (key in old) old - key else old + key
        onFavoritesChanged(next.toSet())
        favorites.value = next
    }
}

internal enum class Outcome { Success, NoChanges, Failure, Cancelled, Unsupported }

internal data class Operation(
    val command: InspectorCommand,
    val time: Instant,
    val millis: Long,
    val outcome: Outcome,
)

internal data class ProviderStatus(
    val running: InspectorCommand? = null,
    val last: Operation? = null,
    val staged: Boolean? = null,
    val unsupported: Set<InspectorCommand> = emptySet(),
)

/** Does not access Featured.updates. Notification ownership stays with the application. */
internal class ProviderControl(
    private val host: InspectorHost,
    connected: Boolean,
) {
    private val state = MutableStateFlow(ProviderStatus())
    val status = state.asStateFlow()
    val available = if (connected) host.commands else emptySet()
    val openingFailed = host.session?.let { it.initializationError != null }

    suspend fun run(command: InspectorCommand): Outcome {
        val before = state.value
        require(command in available && command !in before.unsupported) { "Command is unavailable" }
        check(before.running == null && state.compareAndSet(before, before.copy(running = command))) { "Command in progress" }
        val session = checkNotNull(host.session)
        val time = Clock.System.now()
        val start = TimeSource.Monotonic.markNow()
        var outcome = Outcome.Failure
        try {
            val result =
                when (command) {
                    InspectorCommand.Refresh -> session.refresh()
                    InspectorCommand.Fetch -> session.fetch()
                    InspectorCommand.Activate -> session.activate()
                }
            outcome =
                when (result) {
                    UpdateResult.Success -> Outcome.Success
                    UpdateResult.NoChanges -> Outcome.NoChanges
                    is UpdateResult.Failure -> Outcome.Failure
                }
        } catch (cancel: CancellationException) {
            outcome = Outcome.Cancelled
            throw cancel
        } catch (_: UnsupportedOperationException) {
            outcome = Outcome.Unsupported
        } catch (_: IllegalStateException) {
            // The session can close between the tap and the command starting.
            outcome = Outcome.Failure
        } finally {
            val staged =
                when {
                    command == InspectorCommand.Fetch && outcome == Outcome.Success -> true
                    command == InspectorCommand.Activate && outcome in setOf(Outcome.Success, Outcome.NoChanges) -> false
                    command == InspectorCommand.Refresh && outcome in setOf(Outcome.Success, Outcome.NoChanges) -> null
                    else -> before.staged
                }
            state.value =
                before.copy(
                    last = Operation(command, time, start.elapsedNow().inWholeMilliseconds, outcome),
                    staged = staged,
                    unsupported = if (outcome == Outcome.Unsupported) before.unsupported + command else before.unsupported,
                )
        }
        return outcome
    }
}
