package dev.androidbroadcast.featured.gradle

/**
 * Converts a snake_case key string to a camelCase Kotlin property name.
 *
 * Each segment is fully lowercased before capitalisation so that ALL_CAPS inputs
 * produce the same result as their lowercase equivalents:
 * - `"DARK_MODE"` and `"dark_mode"` both yield `"darkMode"`
 * - `"NEW_CHECKOUT_FLOW"` → `"newCheckoutFlow"`
 * - `"enabled"` → `"enabled"`
 */
internal fun String.toCamelCase(): String =
    split("_")
        .mapIndexed { index, word ->
            if (index == 0) word.lowercase() else word.lowercase().replaceFirstChar { it.uppercase() }
        }.joinToString("")

/**
 * Derives a PascalCase identifier from a Gradle module path.
 *
 * Splits on `:` only; segments containing hyphens or other special characters are
 * preserved as single PascalCase words (e.g. `"feature-checkout"` → `"Feature-checkout"`).
 * Used internally for identifier derivation.
 *
 * Examples:
 * - `":app"` → `"App"`
 * - `":feature:checkout"` → `"FeatureCheckout"`
 * - `":"` → `"Root"`
 */
internal fun String.modulePathToIdentifier(): String =
    removePrefix(":")
        .split(":")
        .filter { it.isNotBlank() }
        .joinToString("") { segment -> segment.replaceFirstChar { it.uppercase() } }
        .ifEmpty { "Root" }

/**
 * Derives a PascalCase file-name suffix from a Gradle module path, safe for use as a
 * Kotlin source-file name component.
 *
 * Unlike [modulePathToIdentifier], this function splits on ALL non-alphanumeric characters
 * (`:`, `-`, `.`, `_`, etc.) so that path segments like `"feature-checkout"` produce
 * `"FeatureCheckout"` rather than `"Feature-checkout"`.
 *
 * Examples:
 * - `":app"` → `"App"`
 * - `":feature:checkout"` → `"FeatureCheckout"`
 * - `":sample:feature-checkout"` → `"SampleFeatureCheckout"`
 * - `":"` → `"Root"`
 */
internal fun String.modulePathToFileSuffix(): String =
    split(Regex("[^A-Za-z0-9]+"))
        .filter { it.isNotBlank() }
        .joinToString("") { segment -> segment.replaceFirstChar { it.uppercase() } }
        .ifEmpty { "Root" }

internal fun String.capitalized(): String = replaceFirstChar { it.uppercase() }

/**
 * Returns the name of the generated `ConfigValues` extension function for this flag.
 *
 * - Boolean flags: `is<Name>Enabled` (e.g. `isDarkModeEnabled`)
 * - All other types (including enum): `get<Name>` (e.g. `getMaxRetries`, `getCheckoutVariant`)
 */
internal fun LocalFlagEntry.extensionFunctionName(): String {
    val capitalized = propertyName.capitalized()
    return if (type == "Boolean") "is${capitalized}Enabled" else "get$capitalized"
}

/**
 * Escapes a bare string value so it is safe to embed inside a Kotlin double-quoted string literal.
 *
 * Escape order matters: `\` must be processed first to avoid double-escaping characters
 * introduced by subsequent replacements.
 *
 * - `\`  → `\\`        (backslash)
 * - `"`  → `\"`        (double-quote)
 * - `$`  → `${'$'}`    (prevents Kotlin string-template interpolation in the generated source)
 * - `\n` → `\\n`       (newline)
 * - `\r` → `\\r`       (carriage return)
 * - `\t` → `\\t`       (tab)
 */
internal fun escapeKotlinString(value: String): String =
    value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("$", "\${'\$'}")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")

/** DSL reports wrap string defaults in quotes while preserving their original contents. */
internal fun LocalFlagEntry.kotlinStringDefault(): String = "\"${escapeKotlinString(defaultValue.removeSurrounding("\""))}\""
