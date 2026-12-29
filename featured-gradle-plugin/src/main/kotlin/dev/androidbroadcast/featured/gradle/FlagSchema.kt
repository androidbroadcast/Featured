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
    val description: String?,
    val default: String,
    val remote: String?,
    val resolver: Resolver,
    val catalog: Boolean = false,
    val required: Boolean = false,
) {
    val path: String get() = "$group.$name"

    fun row(): String =
        listOf(
            "2",
            group,
            name,
            encode(key),
            type,
            getter,
            encode(description.orEmpty()),
            encode(default),
            encode(remote.orEmpty()),
            resolver.name,
        ).joinToString("|") + "|$catalog|$required"

    // The full declaration participates in the symbol. A stale implementation cannot satisfy a new contract.
    val symbol: String by lazy {
        val hash = MessageDigest.getInstance("SHA-256").digest(row().toByteArray())
        (if (catalog) "FlagCatalog" else "Flag") +
            java.util.HexFormat
                .of()
                .formatHex(hash)
    }

    fun call(native: Boolean): String = if (native) "$LINK_PACKAGE.$symbol()" else "$LINK_PACKAGE.$symbol.decision()"

    companion object {
        fun read(row: String): FlagSchema {
            val parts = row.split('|')
            require(parts.size == 12 && parts[0] == "2") { "Unsupported Featured schema version: ${parts.first()}" }
            val field =
                FlagSchema(
                    parts[1],
                    parts[2],
                    decode(parts[3]),
                    parts[4],
                    parts[5],
                    decode(parts[6]).ifEmpty { null },
                    decode(parts[7]),
                    decode(parts[8]).ifEmpty { null },
                    Resolver.valueOf(parts[9]),
                    parts[10].toBooleanStrict(),
                    parts[11].toBooleanStrict(),
                )
            require(field.type in setOf("Boolean", "Int", "Long", "String", "Double")) { "Unknown type for ${field.path}" }
            require(!field.catalog || (field.type == "Boolean" && field.remote == null)) { "Invalid catalog declaration for ${field.path}" }
            require(!field.required || field.catalog)
            field.group.split('.').forEach(::identifier)
            identifier(field.name)
            identifier(field.getter)
            return field
        }
    }
}

internal fun Flag<*>.schema(
    group: String,
    requireCatalog: Boolean = false,
): FlagSchema =
    FlagSchema(
        group,
        name,
        key,
        type,
        getter,
        label,
        base.toString(),
        remote,
        policy ?: Resolver.Standard,
        catalogBound,
        required || (requireCatalog && catalogBound),
    )

internal fun FeaturedExtension.declarations(): List<FlagSchema> =
    groups.flatMap { group -> group.flags.map { it.schema("${group.packageName ?: packageName}.${group.name}", requireCatalog) } }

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
