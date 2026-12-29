@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.overrides.OverrideEditor
import dev.androidbroadcast.featured.overrides.OverridePlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

internal data class PresetEntry(
    val key: String,
    val type: String,
    val value: String,
)

internal class Preset private constructor(
    val entries: List<PresetEntry>,
) {
    fun reviewed(policy: ReportPolicy): Preset = Preset(entries.filter { it.key in policy.safe })

    // Positional tuples keep duplicate keys visible across parsers. Numeric values are strings
    // so transports using IEEE-754 numbers cannot round a 64-bit integer.
    fun json(): String =
        buildJsonArray {
            add(JsonPrimitive(1))
            add(
                buildJsonArray {
                    for ((key, type, value) in entries) {
                        add(JsonArray(listOf(JsonPrimitive(key), JsonPrimitive(type), JsonPrimitive(value))))
                    }
                },
            )
        }.toString()

    fun preview(
        rows: List<FlagReading>,
        editor: OverrideEditor,
    ): OverridePlan {
        val fields = rows.associateBy { it.key }
        require(entries.isNotEmpty()) { "No overrides in this preset" }
        for ((key, type, value) in entries) {
            val row = requireNotNull(fields[key]) { "Unknown flag · $key" }
            require(type == row.flag.type) { "Type changed · $key" }
            require(!row.forced) { "Locked by this build · $key" }
            val decimal =
                when (type) {
                    "Int", "Long" -> integer.matches(value)
                    "Double" -> floatingPoint.matches(value)
                    else -> true
                }
            require(decimal) { "Invalid $type · $key" }
            require(row.flag.param.parseOverride(value) != null) { "Invalid $type · $key" }
        }
        return editor.preview(entries.associate { it.key to it.value })
    }

    companion object {
        // Avoid platform-specific number forms such as JVM type suffixes or hexadecimal floats.
        private val integer = Regex("""[+-]?[0-9]+""")
        private val floatingPoint = Regex("""[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?""")
        private const val MAX_BYTES = 256 * 1024

        fun capture(rows: List<FlagReading>): Preset =
            Preset(rows.filter { it.overridden }.map { PresetEntry(it.key, it.flag.type, it.reading.value.toString()) }.sortedBy { it.key })

        fun decode(input: String): Preset {
            require(input.length <= MAX_BYTES && input.encodeToByteArray().size <= MAX_BYTES) { "Preset exceeds 256 KiB" }
            val root =
                try {
                    Json.parseToJsonElement(input) as? JsonArray
                } catch (_: IllegalArgumentException) {
                    null
                }
            require(root != null && root.size == 2) { "Invalid preset JSON" }
            require(root[0] == JsonPrimitive(1)) { "Unsupported preset version" }
            val records = requireNotNull(root[1] as? JsonArray) { "Expected a list of overrides" }
            val keys = mutableSetOf<String>()

            fun JsonElement.string(): String {
                require(this is JsonPrimitive && isString) { "Expected string key, type and value" }
                return content
            }
            val entries =
                records.map {
                    require(it is JsonArray && it.size == 3) { "Invalid preset entry" }
                    val key = it[0].string()
                    require(keys.add(key)) { "Duplicate flag · $key" }
                    PresetEntry(key, it[1].string(), it[2].string())
                }
            return Preset(entries.sortedBy { it.key })
        }
    }
}

/** Names are local only. Sharing requires a separate allowlisted projection and user action. */
internal class PresetLibrary {
    private val saved = MutableStateFlow<Map<String, Preset>>(emptyMap())
    val entries = saved.asStateFlow()

    fun save(
        name: String,
        preset: Preset,
    ) {
        require(preset.entries.isNotEmpty()) { "No overrides to save" }
        require(name.isNotBlank() && name.trim() !in saved.value) { "Choose a new, non-empty name" }
        saved.value = saved.value + (name.trim() to preset)
    }

    fun rename(
        name: String,
        newName: String,
    ) {
        val current = saved.value
        require(newName.isNotBlank() && newName.trim() !in current) { "Choose a new, non-empty name" }
        saved.value = current - name + (newName.trim() to current.getValue(name))
    }

    fun delete(name: String) {
        saved.value = saved.value - name
    }
}
