package dev.androidbroadcast.featured.gradle

import java.util.Base64

internal data class Mode(
    val force: Boolean? = null,
    val default: Boolean? = null,
    val remote: String? = null,
    val resolver: Resolver = Resolver.Standard,
) {
    val decision get() =
        when (force) {
            true -> Decision.ON
            false -> Decision.OFF
            null -> Decision.DYNAMIC
        }

    fun display(base: String): String =
        when {
            force != null -> "force($force)"
            remote != null -> "remote($remote, $resolver, default=${default ?: base})"
            else -> "local(default=${default ?: base})"
        }
}

@FeaturedPolicyDsl
public open class ModeBuilder internal constructor() {
    internal var mode: Mode? = null

    private fun set(value: Mode) {
        require(mode == null) { "Choose one complete mode: local, remote or force" }
        mode = value
    }

    public fun local(default: Boolean? = null): Unit = set(Mode(default = default))

    public fun force(value: Boolean): Unit = set(Mode(force = value))

    public fun remote(
        key: String,
        resolver: Resolver = Resolver.Standard,
        default: Boolean? = null,
    ) {
        require(key.isNotBlank()) { "Empty remote key" }
        set(Mode(default = default, remote = key, resolver = resolver))
    }
}

public class FlagConfig internal constructor() : ModeBuilder() {
    internal val profiles = mutableMapOf<String, Mode>()

    public fun profile(
        vararg names: String,
        block: ModeBuilder.() -> Unit,
    ) {
        require(names.isNotEmpty())
        val selected = requireNotNull(ModeBuilder().apply(block).mode) { "Empty profile" }
        for (name in names) {
            require(name.isNotBlank() && profiles.put(name, selected) == null) { "Repeated profile $name" }
        }
    }
}

public class Catalog internal constructor() {
    private val entries = mutableMapOf<String, FlagConfig>()

    public operator fun String.invoke(block: FlagConfig.() -> Unit) {
        require(isNotBlank() && this !in entries) { "Duplicate config for $this" }
        val config = FlagConfig().apply(block)
        require(config.mode != null) { "Missing base mode for $this" }
        entries[this] = config
    }

    internal fun rows(owner: String): List<String> =
        entries.flatMap { (key, config) ->
            (config.profiles + ("" to config.mode!!)).map { (profile, mode) ->
                pack("cfg1", owner, key, profile, mode.force, mode.default, mode.remote, mode.resolver)
            }
        }
}

internal fun pack(
    tag: String,
    vararg fields: Any?,
): String = tag + "|" + fields.joinToString("|") { Base64.getUrlEncoder().encodeToString((it?.toString() ?: "").toByteArray()) }

internal fun String.isCatalogRow(): Boolean = startsWith("cfg1|")

internal data class CatalogEntry(
    val owner: String,
    val key: String,
    val profile: String,
    val mode: Mode,
)

internal fun String.configParts(): CatalogEntry {
    require(isCatalogRow()) { "Unsupported catalog metadata" }
    val parts = split('|').drop(1).map { String(Base64.getUrlDecoder().decode(it), Charsets.UTF_8) }

    require(parts.size == 7 && parts[0].isNotBlank() && parts[1].isNotBlank()) { "Invalid catalog record" }
    val force = parts[3].ifEmpty { null }?.toBooleanStrict()
    val base = parts[4].ifEmpty { null }?.toBooleanStrict()
    val resolver = Resolver.valueOf(parts[6])
    require(force == null || (parts[5].isEmpty() && base == null))
    require(parts[5].isNotEmpty() || resolver == Resolver.Standard)
    return CatalogEntry(parts[0], parts[1], parts[2], Mode(force, base, parts[5].ifEmpty { null }, resolver))
}

internal data class Selection(
    val mode: Mode,
    val source: String,
)

internal fun selectCatalog(
    fields: List<FlagSchema>,
    metadata: List<String>,
    profile: String,
    known: Set<String>,
    context: String,
): Map<String, Selection> {
    val configs = metadata.map { it.configParts() }.groupBy { it.key }

    val declarations = fields.associateBy { it.key }
    for ((key, rows) in configs) {
        val owners = rows.map { it.owner }.distinct().sorted()
        require(declarations[key]?.catalog == true) { "Unknown or non-catalog Boolean key $key configured by $owners in $context" }
        require(owners.size == 1 && rows.distinctBy { it.profile }.size == rows.size) {
            "Conflicting configs for $key from $owners in $context"
        }
        require(rows.count { it.profile.isEmpty() } == 1) { "Missing base for $key" }
        rows.forEach {
            require(
                it.profile.isEmpty() || it.profile in known,
            ) { "Unknown profile ${it.profile} for $key from $owners in $context" }
        }
    }
    return fields.filter { it.catalog }.associate { field ->
        val rows = configs[field.key]
        val selection =
            if (rows == null) {
                require(!field.required) { "Missing required config for ${field.key} in $context" }
                Selection(Mode(), "declaration")
            } else {
                val row = rows.singleOrNull { it.profile == profile } ?: rows.single { it.profile.isEmpty() }
                val mode = row.mode
                Selection(mode, row.owner + "/" + row.profile.ifEmpty { "base" })
            }
        field.symbol to selection
    }
}

internal const val CATALOG_PREFIX = "dev/androidbroadcast/featured/catalog/Catalog_"

internal fun Catalog.sources(owner: String): Map<String, String> {
    val records = rows(owner)
    if (records.isEmpty()) return emptyMap()
    // Independently published Gradle roots may share the same project path.
    val identity = records.sorted().joinToString("\n").toByteArray()
    val id =
        "Catalog_" +
            java.util.HexFormat
                .of()
                .formatHex(
                    java.security.MessageDigest
                        .getInstance("SHA-256")
                        .digest(identity),
                )
    val schema = records.joinToString { it.quoted() }
    return mapOf(
        "$id.kt" to
            """
            @file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)
            package dev.androidbroadcast.featured.catalog
            @dev.androidbroadcast.featured.FeaturedKeys(${owner.quoted()}, schema = [$schema])
            internal object $id
            """.trimIndent(),
    )
}
