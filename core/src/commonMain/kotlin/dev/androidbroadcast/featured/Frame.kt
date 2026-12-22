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
    private val layer: Map<String, String>,
    private val failed: Boolean,
) {
    fun <T : Any> resolve(p: ConfigParam<T>): ConfigValue<T> {
        p.fixed?.let { return ConfigValue(it, Source.FORCED) }
        layer[p.key]?.let { p.decode(it) }?.let { return ConfigValue(it, Source.OVERRIDE) }
        val fallback = p.effective
        if (p.remote == null || p.policy == Policy.DefaultOnly) return ConfigValue(fallback, Source.DEFAULT)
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
        return when (p.policy) {
            Policy.Standard -> {
                if (candidate ==
                    null
                ) {
                    ConfigValue(fallback, Source.DEFAULT, status)
                } else {
                    ConfigValue(candidate, Source.REMOTE, status)
                }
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
    }
}
