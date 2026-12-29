@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import kotlin.coroutines.cancellation.CancellationException

@Suppress("UNCHECKED_CAST")
private fun <T : Any> ConfigParam<T>.decode(raw: String): T? =
    when (defaultValue) {
        is String -> raw
        is Boolean -> raw.toBooleanStrictOrNull()
        is Int -> raw.toIntOrNull()
        is Long -> raw.toLongOrNull()
        is Double -> raw.toDoubleOrNull()?.takeIf { it.isFinite() }
        else -> error("Unsupported type for $key")
    } as T?

internal class Frame(
    val remote: RemoteValues?,
    val layer: Layer?,
    val failed: Boolean,
) {
    fun <T : Any> resolve(p: ConfigParam<T>): ConfigValue<T> {
        p.fixed?.let { return ConfigValue(it, Source.FORCED) }
        layer
            ?.entries
            ?.get(p.key)
            ?.let { p.decode(it) }
            ?.let { return ConfigValue(it, Source.OVERRIDE) }
        return automatic(p) { value, _ -> value }
    }

    fun <T : Any> explain(p: ConfigParam<T>): Resolution {
        p.fixed?.let {
            val fixed = ConfigValue(it, Source.FORCED)
            return Resolution(fixed, fixed, null)
        }
        val override = layer?.entries?.get(p.key)?.let { p.decode(it) }
        return automatic(p) { result, candidate ->
            Resolution(override?.let { ConfigValue(it, Source.OVERRIDE) } ?: result, result, candidate)
        }
    }

    // Both paths decode the candidate exactly once. A masked candidate is only needed by QA.
    private inline fun <T : Any, R> automatic(
        p: ConfigParam<T>,
        resultOf: (ConfigValue<T>, T?) -> R,
    ): R {
        val fallback = p.effective
        if (p.remote == null || p.policy == Policy.DefaultOnly) return resultOf(ConfigValue(fallback, Source.DEFAULT), null)
        var status =
            when {
                remote == null -> CandidateStatus.DISCONNECTED
                failed -> CandidateStatus.ERROR
                else -> CandidateStatus.MISSING
            }
        val candidate =
            try {
                remote?.get(p.remote)?.let {
                    status = CandidateStatus.INVALID
                    p.decode(it)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                status = CandidateStatus.ERROR
                null
            }
        if (candidate != null) status = CandidateStatus.PRESENT
        val reading =
            when (p.policy) {
                Policy.Standard -> {
                    candidate?.let { ConfigValue(it, Source.REMOTE, status) }
                        ?: ConfigValue(fallback, Source.DEFAULT, status)
                }

                Policy.DefaultOnly -> {
                    error("Already resolved")
                }

                else -> {
                    val on = candidate == true
                    val result =
                        when (p.policy) {
                            Policy.AllOf -> fallback == true && on
                            Policy.AnyOf -> fallback == true || on
                            else -> on
                        }
                    val source = if (p.policy == Policy.RemoteRequired && candidate != null) Source.REMOTE else Source.COMBINED
                    @Suppress("UNCHECKED_CAST")
                    ConfigValue(result as T, source, status)
                }
            }
        return resultOf(reading, candidate)
    }
}
