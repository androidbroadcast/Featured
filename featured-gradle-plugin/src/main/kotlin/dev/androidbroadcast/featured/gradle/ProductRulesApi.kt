package dev.androidbroadcast.featured.gradle

/** This source is compiled with the application's Rules.kt in a separate process, outside the app. */
internal fun productRulesApi(
    paths: List<String>,
    executable: Boolean = true,
): String =
    buildString {
        appendLine("package featured.rules")
        appendLine("sealed interface FlagRef")
        appendLine("object Flags {")

        fun tree(
            prefix: String,
            fields: List<String>,
            indent: String,
        ) {
            for ((name, nested) in fields.groupBy { it.removePrefix(prefix).substringBefore('.') }.toSortedMap()) {
                val full = prefix + name
                if (full in nested) {
                    require(nested.size == 1) { "Ambiguous Featured rule reference: $full" }
                    appendLine("${indent}object $name : FlagRef")
                } else {
                    appendLine("${indent}object $name {")
                    tree("$full.", nested, "$indent    ")
                    appendLine("$indent}")
                }
            }
        }
        tree("", paths, "    ")
        appendLine("}")
        appendLine("private fun pathOf(flag: FlagRef): String = when (flag) {")
        for (path in paths) appendLine("    Flags.$path -> ${path.quoted()}")
        if (paths.isEmpty()) appendLine("    else -> error(\"No flags in the selected graph\")")
        appendLine("}")
        appendLine(
            """
            @DslMarker annotation class RuleDsl
            @RuleDsl class Action {
                internal var value: String? = null
                    private set
                fun dynamic() = choose("DYNAMIC")
                fun force(value: Boolean) = choose(if (value) "ON" else "OFF")
                private fun choose(decision: String) {
                    require(value == null) { "Choose exactly one decision per replacement" }
                    value = decision
                }
            }
            @RuleDsl class ProductRules {
                private val results = linkedMapOf<String, String>()
                fun replace(flag: FlagRef, action: Action.() -> Unit) {
                    val path = pathOf(flag)
                    require(path !in results) { "Duplicate replacement for " + path }
                    results[path] = requireNotNull(Action().apply(action).value) { "Missing decision for " + path }
                }
                internal fun writeTo(out: java.io.PrintWriter) {
                    results.forEach { (path, value) -> out.println(path + "=" + value) }
                }
            }
            """.trimIndent(),
        )
        if (executable) {
            appendLine(
                """
                fun main(args: Array<String>) {
                    val rules = ProductRules()
                    rules.configure()
                    java.io.File(args.single()).printWriter().use(rules::writeTo)
                }
                """.trimIndent(),
            )
        }
    }
