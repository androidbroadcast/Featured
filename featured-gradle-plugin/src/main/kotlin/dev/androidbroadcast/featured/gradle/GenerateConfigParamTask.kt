package dev.androidbroadcast.featured.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

@CacheableTask
public abstract class GenerateConfigParamTask : DefaultTask() {
    @get:Input public abstract val sources: MapProperty<String, String>

    @get:OutputDirectory public abstract val outputDir: DirectoryProperty

    @TaskAction
    public fun generate() {
        val root = outputDir.get().asFile
        root.deleteRecursively()
        root.mkdirs()
        sources.get().forEach { (name, text) ->
            val file = root.resolve(name)
            file.parentFile.mkdirs()
            file.writeText(text)
        }
    }
}

internal fun String.quoted(): String =
    buildString {
        append('"')
        for (c in this@quoted) {
            when (c) {
                '\\', '"', '$' -> append('\\').append(c)
                in '\u0000'..'\u001f' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
        }
        append('"')
    }

private fun Any?.literal(): String =
    when (this) {
        is String -> quoted()
        is Long -> if (this == Long.MIN_VALUE) "Long.MIN_VALUE" else "${this}L"
        is Int -> if (this == Int.MIN_VALUE) "Int.MIN_VALUE" else toString()
        else -> toString()
    }

private val Flag<*>.referenceType: String
    get() = if (base is Boolean) "FeatureFlag" else "ConfigParam<$type>"

private fun Flag<*>.parameter(group: String): String = if (base is Boolean) "$group.$name.parameter()" else "$group.$name"

private fun Flag<*>.declaration(
    context: Context?,
    link: String?,
): String {
    if (link != null) {
        val native = !link.endsWith(".decision()")
        val owner = link.substringBefore('(').removeSuffix(".decision")

        fun access(name: String): String = if (native) "${owner}_$name()" else "$owner.$name()"
        val forced = "when ($link) { 0 -> false; 1 -> true; else -> null }"
        val effective = "when (${access("base")}) { 0 -> false; 1 -> true; else -> $base }"
        val resolver = "Policy.valueOf(${access("resolver")})"
        return "FeatureFlag(generatedParam<Boolean>(${key.quoted()}, $base, $effective, ${access("remote")}, $resolver, $forced))"
    }
    val args = listOf(key, base, defaults[context] ?: base, remote).joinToString { it.literal() }
    val resolver = policies[context] ?: policy ?: Resolver.Standard
    val value = fixed[context].literal()
    val declaration = "generatedParam<$type>($args, Policy.$resolver, $value)"
    return if (base is Boolean) "FeatureFlag($declaration)" else declaration
}

internal fun FeaturedExtension.render(
    owner: String,
    context: Context?,
    common: Boolean,
    native: Boolean = false,
): Map<String, String> =
    groups.filter { it.flags.isNotEmpty() }.associate { group ->
        val name = group.name
        val pkg = group.packageName ?: packageName
        val visibility = (group.visibility ?: visibility).name.lowercase()
        val actual = context?.kmp == true
        val suffix = if (actual) "Platform" else ""
        val fields = group.flags.joinToString { it.parameter(name) }
        val keys = group.flags.joinToString { it.key.quoted() }
        val metadata = group.flags.associateWith { it.schema("$pkg.$name", requireCatalog) }
        val schema = metadata.values.joinToString { it.row().quoted() }

        fun link(flag: Flag<*>): String? = metadata.getValue(flag).takeIf { it.catalog }?.call(native)
        val snapshot = "${name}Snapshot"
        "${pkg.replace('.','/')}/$name$suffix.kt" to
            buildString {
                appendLine("@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)")
                appendLine("package $pkg")
                appendLine("import dev.androidbroadcast.featured.*")
                if (!actual) {
                    appendLine("@FeaturedKeys(${("$owner:$pkg.$name").quoted()}, $keys, schema = [$schema])")
                    appendLine("$visibility object $name : ConfigGroup<$snapshot>(::$snapshot, { listOf($fields) }) {")
                    for (p in group.flags) {
                        val value = if (common) "create${name}_${p.name}()" else p.declaration(context, link(p))
                        appendLine("    public val ${p.name}: ${p.referenceType} = $value")
                    }
                    appendLine("}")
                    appendLine(
                        "$visibility class $snapshot internal constructor(_captured: ConfigSnapshot) : ConfigGroup.Snapshot(_captured) {",
                    )
                    for (p in group.flags.filterNot { it.base is Boolean }) {
                        appendLine("    public val ${p.name}: ${p.type} get() = this[$name.${p.name}]")
                    }
                    appendLine("}")
                }
                for (p in group.flags) {
                    val method = "fun ConfigReader.${p.getter}(): ${p.type}"
                    val factory = "fun create${name}_${p.name}(): ${p.referenceType}"
                    if (common) {
                        appendLine("internal expect $factory")
                        appendLine("$visibility expect $method")
                    } else {
                        val binding = link(p)
                        if (actual) appendLine("internal actual $factory = ${p.declaration(context, binding)}")
                        val fixed = p.fixed[context]
                        fixed?.let { appendLine("@FeaturedConstant(${it.toString().quoted()})") }
                        val modifier = if (actual) "actual " else ""
                        val dynamic = "this[${p.parameter(name)}]"
                        val read =
                            when {
                                binding != null -> "when ($binding) { 0 -> false; 1 -> true; else -> $dynamic }"
                                fixed is Boolean -> fixed.toString()
                                else -> dynamic
                            }
                        appendLine("$visibility $modifier$method = $read")
                    }
                }
            }
    } + if (finalProduct || context?.kmp == true) emptyMap() else catalog.sources(owner)
