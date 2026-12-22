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

private fun Flag<*>.declaration(context: Context?): String {
    val args = listOf(key, base, defaults[context] ?: base, remote).joinToString { it.literal() }
    val resolver = policies[context] ?: policy ?: Resolver.Standard
    return "generatedParam<$type>($args, Policy.$resolver, ${fixed[context].literal()})"
}

internal fun FeaturedExtension.render(
    owner: String,
    context: Context?,
    common: Boolean,
): Map<String, String> =
    groups.filter { it.flags.isNotEmpty() }.associate { group ->
        val name = group.name
        val pkg = group.packageName ?: packageName
        val visibility = (group.visibility ?: visibility).name.lowercase()
        val actual = context?.kmp == true
        val suffix = if (actual) "Platform" else ""
        val fields = group.flags.joinToString { "$name.${it.name}" }
        val keys = group.flags.joinToString { it.key.quoted() }
        val snapshot = "${name}Snapshot"
        "${pkg.replace('.','/')}/$name$suffix.kt" to
            buildString {
                appendLine("@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)")
                appendLine("package $pkg")
                appendLine("import dev.androidbroadcast.featured.*")
                if (!actual) {
                    appendLine("@FeaturedKeys(${("$owner:$pkg.$name").quoted()}, $keys)")
                    appendLine("$visibility object $name : ConfigGroup<$snapshot>(::$snapshot, { listOf($fields) }) {")
                    for (p in group.flags) {
                        val value = if (common) "create${name}_${p.name}()" else p.declaration(context)
                        appendLine("    public val ${p.name}: ConfigParam<${p.type}> = $value")
                    }
                    appendLine("}")
                    appendLine("$visibility class $snapshot internal constructor(private val _captured: ConfigSnapshot) {")
                    for (p in group.flags) {
                        appendLine("    public val ${p.name}: ${p.type} get() = _captured[$name.${p.name}]")
                    }
                    appendLine("    public fun <T : Any> inspect(param: ConfigParam<T>): ConfigValue<T> = _captured.inspect(param)")
                    appendLine("}")
                }
                for (p in group.flags) {
                    val method = "fun ConfigReader.${p.getter}(): ${p.type}"
                    val factory = "fun create${name}_${p.name}(): ConfigParam<${p.type}>"
                    if (common) {
                        appendLine("internal expect $factory")
                        appendLine("$visibility expect $method")
                    } else {
                        if (actual) appendLine("internal actual $factory = ${p.declaration(context)}")
                        p.fixed[context]?.let { appendLine("@FeaturedConstant(${it.toString().quoted()})") }
                        val modifier = if (actual) "actual " else ""
                        appendLine("$visibility $modifier$method = this[$name.${p.name}]")
                    }
                }
            }
    }
