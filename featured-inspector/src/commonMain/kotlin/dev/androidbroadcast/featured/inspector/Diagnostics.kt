@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.resolverPolicy

internal fun FlagReading.explanation(showValues: Boolean = true): String {
    val policy = flag.param.resolverPolicy()
    if (!showValues) {
        return when {
            forced -> "Build fixed the result. Override and resolver skipped."
            overridden -> "Override won. Automatic result masked."
            else -> "Resolver won. No build lock or override."
        }
    }
    if (forced) return "FORCED → ${reading.value}. Override and remote candidate not evaluated."
    val candidate =
        when {
            status == CandidateStatus.UNUSED -> "not evaluated"
            candidateValue != null -> candidateValue.displayValue()
            else -> status.name
        }
    val operand = if (candidateValue == null) "$candidate (false)" else candidate
    val expression =
        when {
            status == CandidateStatus.UNUSED -> "Build default"
            policy == Policy.AllOf -> "$buildDefault && $operand"
            policy == Policy.AnyOf -> "$buildDefault || $operand"
            policy == Policy.RemoteRequired -> "Remote required · $operand"
            candidateValue == null -> "$candidate · build default"
            else -> "Active candidate"
        }
    val automaticResult = "$expression → ${automatic.value.displayValue()} (${automatic.source})"
    return if (overridden) {
        "OVERRIDE → ${reading.value.displayValue()}. Without override · $automaticResult"
    } else {
        "No force or override. $automaticResult"
    }
}

// Compose previews and clipboard use the same immutable text. Raw remote payloads, errors,
// account identifiers and arbitrary descriptions are never part of the representation.
internal fun FlagReading.report(policy: ReportPolicy): String =
    buildString {
        val include = key in policy.safe

        fun field(
            kind: ReportField,
            value: () -> String,
        ) {
            if (kind in policy.fields) appendLine("${kind.name} · ${value().replace("\r", "\\r").replace("\n", "\\n")}")
        }
        field(ReportField.Key) { key }
        field(ReportField.Group) { flag.group }
        field(ReportField.Type) { flag.type }
        field(ReportField.Build) {
            val declaration = flag.declaration
            listOfNotNull(declaration?.output, declaration?.profile, declaration?.origin).joinToString(" · ").ifEmpty { "Unknown" }
        }
        field(ReportField.Source) { reading.source.name + if (include) " · ${reading.value.displayValue()}" else "" }
        field(ReportField.Policy) { flag.param.resolverPolicy().name }
        field(ReportField.Candidate) {
            val masked = if (overridden) "Automatic · " else ""
            masked + status.name + if (include && candidateValue != null) " · ${candidateValue.displayValue()}" else ""
        }
        // The explanation also names the winner, policy and candidate. Never reconstruct
        // excluded fields through the expression, even for an allowlisted flag.
        if (policy.fields.containsAll(listOf(ReportField.Source, ReportField.Policy, ReportField.Candidate))) {
            field(ReportField.Explanation) {
                val defaults =
                    if (include && ReportField.Build in policy.fields) {
                        "Base ${flag.param.defaultValue} · build $buildDefault. "
                    } else {
                        "Values redacted. "
                    }
                defaults + explanation(include && ReportField.Build in policy.fields)
            }
        }
    }.trimEnd()
