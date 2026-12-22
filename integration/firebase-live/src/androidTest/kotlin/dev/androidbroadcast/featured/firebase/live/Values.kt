@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.firebase.live

import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.generatedParam

internal const val LIMIT = "featured_375_limit"
internal const val MARKER = "featured_375_stage"
private const val ZERO = "featured_375_zero"
private const val TITLE = "featured_375_title"

private val stage = generatedParam(MARKER, "local", remote = MARKER)
private val limit = generatedParam(LIMIT, 40, remote = LIMIT)
private val zero = generatedParam(ZERO, 5L, remote = ZERO)
private val title = generatedParam(TITLE, "fallback", remote = TITLE)

internal enum class Version(
    val parameters: Map<String, String>,
) {
    LOCAL(emptyMap()),
    A(mapOf(MARKER to "A", LIMIT to "42", ZERO to "7", TITLE to "alpha")),
    B(mapOf(MARKER to "B", ZERO to "0", TITLE to "")),
    C(mapOf(MARKER to "C", ZERO to "0", TITLE to "")),
    ;

    /** Check retained snapshots without consulting the current SDK. */
    fun verify(
        reader: ConfigReader,
        sdk: FirebaseRemoteConfig? = null,
    ): String {
        fun <T : Any> inspect(
            param: ConfigParam<T>,
            decode: (String) -> T,
        ): String {
            val raw = parameters[param.key]
            val value = reader.inspect(param)
            val remote = raw != null
            val expected = raw?.let(decode) ?: param.defaultValue
            check(value.value == expected && reader[param] == expected) { "value ${param.key}" }
            check(value.source == if (remote) Source.REMOTE else Source.DEFAULT) { "source ${param.key}" }
            check(value.candidate == if (remote) CandidateStatus.PRESENT else CandidateStatus.MISSING) {
                "candidate ${param.key}"
            }
            val origin =
                when {
                    remote -> FirebaseRemoteConfig.VALUE_SOURCE_REMOTE
                    param.key == LIMIT -> FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT
                    else -> FirebaseRemoteConfig.VALUE_SOURCE_STATIC
                }
            if (sdk != null) {
                val sdkValue = sdk.getValue(param.key)
                check(sdkValue.source == origin) { "SDK origin ${param.key}" }
                check(sdkValue.asString() == (raw ?: if (param.key == LIMIT) "99" else "")) { "SDK value ${param.key}" }
            }
            // Only report the four known fixture values after successful comparison.
            val sdkSource =
                when (origin) {
                    FirebaseRemoteConfig.VALUE_SOURCE_REMOTE -> "REMOTE"
                    FirebaseRemoteConfig.VALUE_SOURCE_DEFAULT -> "DEFAULT"
                    else -> "STATIC"
                }
            return "${param.key.removePrefix("featured_375_")}=\"$expected\"/${value.source}/sdk=$sdkSource"
        }

        return listOf(
            inspect(stage) { it },
            inspect(limit, String::toInt),
            inspect(zero, String::toLong),
            inspect(title) { it },
        ).joinToString(" ")
    }
}
