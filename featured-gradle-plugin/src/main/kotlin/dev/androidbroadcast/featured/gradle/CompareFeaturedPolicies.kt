package dev.androidbroadcast.featured.gradle

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

internal fun Project.registerPolicyComparison() {
    val directory = layout.buildDirectory.dir("featured")
    val root = layout.projectDirectory

    fun report(name: String) = providers.gradleProperty("featured.$name").map { root.file(it) }
    val before = report("before")
    val after = report("after")
    tasks.register("compareFeaturedPolicies", CompareFeaturedPolicies::class.java) {
        it.group = "featured"
        it.description = "Compare existing policy.json reports (-Pfeatured.before and -Pfeatured.after)"
        it.before.set(before)
        it.after.set(after)
        it.comparison.set(directory.map { dir -> dir.file("comparison.txt") })
    }
}

private const val FORMAT = "featured-policy-1"

internal fun policyReport(
    context: String,
    fields: List<FlagSchema>,
    selections: Map<String, Selection>,
): String {
    val flags =
        fields.filter { it.type == "Boolean" }.sortedBy { it.key }.map { field ->
            val selection = if (field.catalog) selections.getValue(field.symbol) else null
            val mode = selection?.mode
            mapOf(
                "key" to field.key,
                "owner" to field.path,
                "rule" to
                    when {
                        selection == null -> "producer"
                        selection.replacement -> "profile"
                        selection.source == "declaration" -> "declaration"
                        else -> "base"
                    },
                "source" to (selection?.source ?: "producer"),
                "mode" to (mode?.display(field.default) ?: "inline"),
                "decision" to
                    when (mode?.decision) {
                        Decision.ON -> "force(true)"
                        Decision.OFF -> "force(false)"
                        Decision.DYNAMIC -> "dynamic()"
                        null -> "producer"
                    },
            )
        }
    return JsonOutput.toJson(mapOf("format" to FORMAT, "output" to context, "flags" to flags)) + "\n"
}

private data class PolicyReport(
    val output: String,
    val flags: Map<String, String>,
)

private fun parseReport(
    text: String,
    input: String,
): PolicyReport {
    try {
        val root = JsonSlurper().parseText(text) as Map<*, *>
        require(root["format"] == FORMAT) { "expected $FORMAT" }
        val output = root["output"] as String
        require(output.isNotBlank())
        val flags = mutableMapOf<String, String>()
        for (row in root["flags"] as List<*>) {
            val fields = row as Map<*, *>

            fun field(name: String) = (fields[name] as String).also { require(it.isNotBlank()) }
            val key = field("key")
            val rule = field("rule")
            val decision = field("decision")
            require(rule in setOf("producer", "declaration", "base", "profile"))
            require(decision in setOf("producer", "dynamic()", "force(true)", "force(false)"))
            require(key !in flags) { "duplicate key $key" }
            val detail = field("mode").takeUnless { it == decision }?.let { " $it" }.orEmpty()
            flags[key] = "${field("owner")} $decision$detail [$rule] ${field("source")}"
        }
        return PolicyReport(output, flags)
    } catch (failure: Exception) {
        throw IllegalArgumentException("Incompatible Featured policy report ($input): ${failure.message}", failure)
    }
}

internal fun comparePolicies(
    before: String,
    after: String,
): String {
    val left = parseReport(before, "before")
    val right = parseReport(after, "after")

    // Quote each free-form field to keep arbitrary keys and remote names on a single line.
    fun String?.show() = this?.let { JsonOutput.toJson(it) } ?: "<missing>"
    return buildString {
        appendLine("Before ${left.output.show()}")
        appendLine("After  ${right.output.show()}")
        for (key in (left.flags.keys + right.flags.keys).sorted()) {
            val old = left.flags[key]
            val new = right.flags[key]
            val change =
                when {
                    old == null -> "ADDED"
                    new == null -> "REMOVED"
                    old != new -> "CHANGED"
                    else -> "UNCHANGED"
                }
            appendLine("$change ${key.show()} ${old.show()} -> ${new.show()}")
        }
    }
}

/** Compares two already built outputs. Neither application nor any producer is a task dependency. */
@CacheableTask
public abstract class CompareFeaturedPolicies : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val before: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val after: RegularFileProperty

    @get:OutputFile public abstract val comparison: RegularFileProperty

    @TaskAction
    public fun compare() {
        val text = comparePolicies(before.get().asFile.readText(), after.get().asFile.readText())
        comparison.get().asFile.writeText(text)
        logger.lifecycle(text)
    }
}
