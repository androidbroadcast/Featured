@file:OptIn(ExperimentalObjCRefinement::class)

package dev.androidbroadcast.featured

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmSynthetic
import kotlin.native.HiddenFromObjC

/** Binary bridge for generated declarations and first-party integrations. */
@RequiresOptIn(level = RequiresOptIn.Level.ERROR, message = "Featured infrastructure only. Declare parameters in Gradle.")
@Retention(AnnotationRetention.BINARY)
public annotation class FeaturedInternalApi

@FeaturedInternalApi
public enum class Policy { Standard, DefaultOnly, RemoteRequired, AllOf, AnyOf }

@OptIn(FeaturedInternalApi::class)
public class ConfigParam<T : Any> private constructor(
    public val key: String,
    public val defaultValue: T,
    internal val effective: T,
    internal val remote: String?,
    internal val policy: Policy,
    internal val fixed: T?,
) {
    // An internal constructor is callable from Java. Keep construction behind the generator bridge.
    internal companion object {
        @JvmSynthetic
        internal fun <T : Any> create(
            key: String,
            base: T,
            effective: T,
            remote: String?,
            policy: Policy,
            fixed: T?,
        ): ConfigParam<T> = ConfigParam(key, base, effective, remote, policy, fixed)
    }
}

/** An opaque reference for overrides and test inputs. Read flags through generated getters. */
public class FeatureFlag
    @FeaturedInternalApi
    public constructor(
        @get:JvmSynthetic internal val descriptor: ConfigParam<Boolean>,
    )

@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
public fun FeatureFlag.parameter(): ConfigParam<Boolean> = descriptor

@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
public fun <T : Any> generatedParam(
    key: String,
    base: T,
    effective: T = base,
    remote: String? = null,
    policy: Policy = Policy.Standard,
    fixed: T? = null,
): ConfigParam<T> = ConfigParam.create(key, base, effective, remote, policy, fixed)

@FeaturedInternalApi
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class FeaturedKeys(
    public val owner: String,
    public vararg val keys: String,
    public val schema: Array<String> = [],
)

@FeaturedInternalApi
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
public annotation class FeaturedConstant(
    public val literal: String,
)

public enum class Source { DEFAULT, REMOTE, COMBINED, OVERRIDE, FORCED }

public enum class CandidateStatus { UNUSED, DISCONNECTED, MISSING, INVALID, ERROR, PRESENT }

public data class ConfigValue<T : Any>(
    public val value: T,
    public val source: Source,
    public val candidate: CandidateStatus = CandidateStatus.UNUSED,
)

public sealed interface ConfigReader {
    public fun <T : Any> defaultValue(param: ConfigParam<T>): T = param.effective

    public operator fun <T : Any> get(param: ConfigParam<T>): T = inspect(param).value

    public fun <T : Any> inspect(param: ConfigParam<T>): ConfigValue<T>
}

public abstract class ConfigGroup<S : Any>
    @FeaturedInternalApi
    public constructor(
        internal val project: (ConfigSnapshot) -> S,
        @get:JvmSynthetic internal val fields: () -> List<ConfigParam<*>>,
    ) {
        /** Generated snapshots share the same reader extensions as a live session. */
        public abstract class Snapshot
            @FeaturedInternalApi
            public constructor(
                snapshot: ConfigSnapshot,
            ) : ConfigReader by snapshot
    }

@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
public fun ConfigGroup<*>.parameters(): List<ConfigParam<*>> = fields()

@FeaturedInternalApi
public val ConfigParam<*>.remoteKey: String?
    get() = remote

/** The selected build can use a different resolver from the declaration in the schema. */
@FeaturedInternalApi
@JvmSynthetic
@HiddenFromObjC
public fun ConfigParam<*>.resolverPolicy(): Policy = policy
