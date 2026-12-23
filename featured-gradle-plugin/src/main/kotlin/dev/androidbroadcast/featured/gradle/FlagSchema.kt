package dev.androidbroadcast.featured.gradle

import java.security.MessageDigest
import java.util.Base64

internal const val LINK_PACKAGE = "dev.androidbroadcast.featured.link.v1"

private fun encode(text: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())

private fun decode(text: String): String = String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8)

/** One versioned row per field, stored next to FeaturedKeys in JVM and KLIB metadata. */
internal data class FlagSchema(
    val group: String,
    val name: String,
    val key: String,
    val type: String,
    val getter: String,
    val category: FlagCategory?,
    val default: String,
    val remote: String?,
    val resolver: Resolver,
) {
    val path: String get() = "$group.$name"

    fun row(): String =
        listOf(
            "1",
            group,
            name,
            encode(key),
            type,
            getter,
            category?.name.orEmpty(),
            encode(default),
            encode(remote.orEmpty()),
            resolver.name,
        ).joinToString("|")

    // The full declaration participates in the symbol. A stale implementation cannot satisfy a new contract.
    val symbol: String by lazy {
        val hash = MessageDigest.getInstance("SHA-256").digest(row().toByteArray())
        "Flag" +
            java.util.HexFormat
                .of()
                .formatHex(hash)
    }

    fun call(native: Boolean): String = if (native) "$LINK_PACKAGE.$symbol()" else "$LINK_PACKAGE.$symbol.decision()"

    companion object {
        fun read(row: String): FlagSchema {
            val parts = row.split('|')
            require(parts.size == 10 && parts[0] == "1") { "Unsupported Featured schema version: ${parts.first()}" }
            val field =
                FlagSchema(
                    parts[1],
                    parts[2],
                    decode(parts[3]),
                    parts[4],
                    parts[5],
                    parts[6].takeIf(String::isNotEmpty)?.let(FlagCategory::valueOf),
                    decode(parts[7]),
                    decode(parts[8]).ifEmpty { null },
                    Resolver.valueOf(parts[9]),
                )
            require(field.type in setOf("Boolean", "Int", "Long", "String", "Double")) { "Unknown type for ${field.path}" }
            require(field.type == "Boolean" || field.category == null) { "Invalid category for ${field.path}" }
            field.group.split('.').forEach(::identifier)
            identifier(field.name)
            identifier(field.getter)
            return field
        }
    }
}

internal fun Flag<*>.schema(group: String): FlagSchema =
    FlagSchema(group, name, key, type, getter, category, base.toString(), remote, policy ?: Resolver.Standard)

internal fun FeaturedExtension.declarations(): List<FlagSchema> =
    groups.flatMap { group -> group.flags.map { it.schema("${group.packageName ?: packageName}.${group.name}") } }

internal fun validateSchema(
    rows: List<String>,
    group: String,
    keys: List<String>,
    owner: String,
): List<FlagSchema> {
    require(rows.isNotEmpty()) { "Missing Featured schema for $owner. Rebuild the producer with the matching plugin" }
    val fields = rows.map(FlagSchema::read)
    require(fields.map { it.key } == keys && fields.all { it.group == group.replace('/', '.') }) {
        "Incompatible Featured schema for $owner ($group)"
    }
    return fields
}
