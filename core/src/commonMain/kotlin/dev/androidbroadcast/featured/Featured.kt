@file:OptIn(FeaturedInternalApi::class, ExperimentalObjCRefinement::class)

package dev.androidbroadcast.featured

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmSynthetic
import kotlin.native.HiddenFromObjC

/** Each publication has a fresh identity, including a reset to an earlier value. */
@FeaturedInternalApi
public class Layer(
    values: Map<String, String>,
) {
    internal val entries = values.toMap()
}

@FeaturedInternalApi
public interface LayerBinding {
    public val state: StateFlow<Layer>

    public suspend fun prepare()
}

@FeaturedInternalApi
public fun ConfigParam<*>.requireMutable() {
    require(fixed == null) { "Cannot change forced parameter '$key'" }
}

private fun ConfigParam<*>.usesRemote(): Boolean = fixed == null && remote != null && policy != Policy.DefaultOnly

public class FeaturedBuilder internal constructor() {
    internal var remote: RemoteConfig? = null
    internal var binding: LayerBinding? = null

    public fun provider(provider: RemoteConfig) {
        check(remote == null) { "Only one remote provider is allowed" }
        remote = provider
    }

    @FeaturedInternalApi
    public fun bind(layer: LayerBinding) {
        check(binding == null) { "Only one layer is allowed" }
        binding = layer
    }
}

public class Featured private constructor(
    private val provider: RemoteConfig?,
    binding: LayerBinding?,
    /** Opening failure, retained for diagnostics even after the active source recovers. */
    public val initializationError: Throwable? = null,
    failedVersion: RemoteValues? = null,
) : AutoCloseable {
    private val closed = MutableStateFlow(false)
    public val configValues: ConfigValues = ConfigValues(provider, binding, closed, failedVersion)
    public val updates: Flow<PendingUpdate>
        get() = (provider?.updates ?: unsupported("updates")).untilClosed(closed)

    public suspend fun refresh(): UpdateResult = command { refresh() }

    public suspend fun fetch(): UpdateResult = command(activates = false) { fetch() }

    public suspend fun activate(): UpdateResult = command { activate() }

    private suspend fun command(
        activates: Boolean = true,
        call: suspend RemoteConfig.() -> UpdateResult,
    ): UpdateResult {
        check(!closed.value) { "Featured is closed" }
        val remote = provider ?: unsupported("remote operations")
        return try {
            remote.call().also { if (activates && it !is UpdateResult.Failure) configValues.recovered() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (unsupported: UnsupportedOperationException) {
            throw unsupported
        } catch (error: Exception) {
            UpdateResult.Failure(error)
        }
    }

    override fun close() {
        closed.value = true
    }

    public companion object {
        public suspend fun create(configure: FeaturedBuilder.() -> Unit = {}): Featured {
            val builder = FeaturedBuilder().apply(configure)
            builder.binding?.prepare()
            val remote = builder.remote ?: return Featured(null, builder.binding)
            // Only the version at the start of this attempt can inherit its failure.
            // initialize() itself or a peer may publish while the call is suspended.
            val opening = remote.active.value
            try {
                remote.initialize()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                val failed = opening.takeIf { it === remote.active.value }
                return Featured(remote, builder.binding, error, failed)
            }
            return Featured(remote, builder.binding)
        }
    }
}

public class ConfigSnapshot internal constructor(
    private val frame: Frame,
) : ConfigReader {
    override fun <T : Any> inspect(param: ConfigParam<T>): ConfigValue<T> = frame.resolve(param)
}

/** Diagnostic projection of one resolution, including the result without the mutable layer. */
@FeaturedInternalApi
@HiddenFromObjC
public data class Resolution(
    public val reading: ConfigValue<*>,
    public val automatic: ConfigValue<*>,
    public val candidate: Any?,
)

/** The layer identity lets an editor reject a confirmation based on an outdated preview. */
@FeaturedInternalApi
@HiddenFromObjC
public data class DiagnosticFrame(
    public val rows: List<Resolution>,
    public val layer: Layer?,
    public val stable: Boolean,
    public val connected: Boolean,
    public val initializationFailed: Boolean,
)

public class ConfigValues internal constructor(
    private val provider: RemoteConfig?,
    @property:FeaturedInternalApi public val binding: LayerBinding?,
    private val closed: StateFlow<Boolean>,
    failed: RemoteValues?,
) : ConfigReader {
    private val failedVersion = MutableStateFlow(failed)

    internal fun recovered() {
        failedVersion.value = null
    }

    // Double collect: the remote read is the linearization point. A writer never
    // republishes a Layer object, so a change and change back also causes a retry.
    private fun capture(readRemote: Boolean = true): Frame {
        val state = binding?.state
        while (true) {
            val failed = failedVersion.value
            val before = state?.value
            val remote = if (readRemote) provider?.active?.value else null
            if (before === state?.value && failed === failedVersion.value) {
                if (remote != null && failed != null && remote !== failed) recovered()
                return Frame(remote, before, failed != null && failed === remote)
            }
        }
    }

    override fun <T : Any> inspect(param: ConfigParam<T>): ConfigValue<T> = capture(param.usesRemote()).resolve(param)

    public suspend fun snapshot(): ConfigSnapshot {
        val frame = capture()
        if (frame.remote != null && frame.remote !is StableValues) unsupported("snapshot")
        return ConfigSnapshot(frame)
    }

    public suspend fun <S : Any> snapshot(group: ConfigGroup<S>): S = group.project(snapshot())

    private fun changes(
        remote: Boolean,
        diagnostics: Boolean = false,
    ): Flow<Unit> {
        val active = if (remote) provider?.active ?: flowOf(null) else flowOf(null)
        val layer = binding?.state ?: flowOf(null)
        // A successful command can clear a startup failure without changing either
        // input. Keep diagnostic collectors alive until close even for local-only catalogs.
        val events =
            if (diagnostics) {
                combine(active, layer, failedVersion) { _, _, _ -> Unit }
            } else {
                combine(active, layer) { _, _ -> Unit }
            }
        return events.untilClosed(closed)
    }

    public fun <T : Any> observe(param: ConfigParam<T>): Flow<T> =
        changes(param.usesRemote())
            .map { get(param) }
            .distinctUntilChanged()

    /** Read diagnostics for all selected parameters from the same frame. */
    @FeaturedInternalApi
    @JvmSynthetic
    @HiddenFromObjC
    public fun inspectAll(params: List<ConfigParam<*>>): List<ConfigValue<*>> {
        val frame = capture(readRemote = params.any { it.usesRemote() })
        return params.map { frame.resolve(it) }
    }

    /** Track provenance and candidate status even when the effective values stay the same. */
    @FeaturedInternalApi
    @JvmSynthetic
    @HiddenFromObjC
    public fun observeInspections(params: List<ConfigParam<*>>): Flow<List<ConfigValue<*>>> =
        changes(params.any { it.usesRemote() }, diagnostics = true)
            .map { inspectAll(params) }
            .distinctUntilChanged()

    @FeaturedInternalApi
    @JvmSynthetic
    @HiddenFromObjC
    public fun diagnosticFrame(params: List<ConfigParam<*>>): DiagnosticFrame {
        val remote = params.any { it.usesRemote() }
        val frame = capture(readRemote = remote)
        return DiagnosticFrame(
            params.map { frame.explain(it) },
            frame.layer,
            frame.remote == null || frame.remote is StableValues,
            provider != null,
            if (remote) frame.failed else failedVersion.value != null,
        )
    }

    @FeaturedInternalApi
    @JvmSynthetic
    @HiddenFromObjC
    public fun observeDiagnostics(params: List<ConfigParam<*>>): Flow<DiagnosticFrame> =
        changes(remote = params.any { it.usesRemote() }, diagnostics = true)
            .map { diagnosticFrame(params) }
            .distinctUntilChanged()

    @FeaturedInternalApi
    @JvmSynthetic
    @HiddenFromObjC
    public fun requireOpen() {
        check(!closed.value) { "Featured is closed" }
    }

    public fun <S : Any> snapshots(group: ConfigGroup<S>): Flow<S> =
        changes(true)
            .map { snapshot() }
            .distinctUntilChanged { a, b -> group.fields().all { a[it] == b[it] } }
            .map { group.project(it) }

    @FeaturedInternalApi
    public companion object {
        public fun isolated(binding: LayerBinding): ConfigValues = ConfigValues(null, binding, MutableStateFlow(false), null)
    }
}

private class SessionClosed : CancellationException("Featured session closed")

private fun <T> Flow<T>.untilClosed(closed: StateFlow<Boolean>): Flow<T> =
    channelFlow {
        if (closed.value) return@channelFlow
        val collector = async { collect { send(it) } }
        val watcher =
            launch {
                closed.first { it }
                collector.cancel(SessionClosed())
            }
        try {
            // Await the upstream result. Joining alone loses provider cancellation.
            collector.await()
        } catch (_: SessionClosed) {
            // Only our watcher can terminate a subscription successfully this way.
        } finally {
            watcher.cancel()
        }
    }.buffer(0)
