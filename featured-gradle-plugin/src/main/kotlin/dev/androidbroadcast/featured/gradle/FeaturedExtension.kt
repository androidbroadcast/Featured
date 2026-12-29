package dev.androidbroadcast.featured.gradle

public enum class Resolver { Standard, DefaultOnly, RemoteRequired, AllOf, AnyOf }

public enum class FeaturedVisibility { PUBLIC, INTERNAL }

public class Target internal constructor(
    internal val name: String,
)

internal data class Context(
    val name: String,
    val kmp: Boolean,
)

public class OverrideOptions {
    internal val variants = mutableSetOf<String>()

    public fun enableFor(vararg names: String) {
        variants.addAll(names)
    }
}

public class InspectorOptions {
    internal val variants = mutableSetOf<String>()
    internal var configureDesktop: (String) -> Unit = {}
    internal var configureIos: () -> Unit = {}

    /** Generate the app-wide inspector only for these exact Android application variants. */
    public fun enableFor(vararg names: String) {
        variants.addAll(names)
    }

    /** Create a separate JVM debug compilation and runFeaturedDebug launcher. */
    public fun desktopDebug(mainClass: String) {
        require(mainClass.isNotBlank()) { "desktopDebug requires the fully qualified debug main class" }
        configureDesktop(mainClass)
    }

    /** Add the inspector to the debug frameworks of this project's iOS targets. */
    public fun iosDebug() {
        configureIos()
    }
}

public class CompilerOptions {
    public var enabled: Boolean = true
}

public open class FeaturedExtension {
    public var packageName: String = "dev.androidbroadcast.featured.generated"
    public var visibility: FeaturedVisibility = FeaturedVisibility.INTERNAL
    internal val groups = mutableListOf<FlagGroup>()
    internal val storage = OverrideOptions()
    internal val inspector = InspectorOptions()
    internal val compiler = CompilerOptions()
    internal var product: ProductPolicies? = null
    internal var configureProduct: (ProductPolicies) -> Unit = {}
    internal var configureContracts: (() -> Unit)? = null

    internal val catalog = Catalog()
    internal var requireCatalog = false
        private set
    internal var finalProduct = false
    internal val testProfiles = mutableMapOf<String?, String>()

    /**
     * Select a catalog profile for isolated library tests. An exact JVM test or Native test link
     * task name overrides the module-wide selection. Without a selection tests use base modes.
     */
    public fun testProfile(
        name: String,
        task: String? = null,
    ) {
        validateProfileName(name)
        require(task == null || task.isNotBlank()) { "Expected a test task name" }
        require(task !in testProfiles) { "Duplicate Featured test profile for ${task ?: "all tests"}" }
        testProfiles[task] = name
    }

    internal fun testProfileFor(task: String): String = testProfiles[task] ?: testProfiles[null].orEmpty()

    /** Require an explicit mode for every catalog Boolean declared here, including earlier groups. */
    public fun requireConfigByDefault() {
        requireCatalog = true
    }

    /** Supply complete modes for catalog-enabled declarations in the selected graph. */
    public fun config(block: Catalog.() -> Unit) {
        catalog.block()
    }

    public fun profiles(block: ProductPolicies.() -> Unit) {
        require(product == null) { "Declare profiles once per application" }
        finalProduct = true
        val model = ProductPolicies()
        model.block()
        product = model
        configureProduct(model)
    }

    public fun flags(
        name: String,
        block: FlagGroup.() -> Unit,
    ) {
        val group = FlagGroup(name).apply(block)
        groups += group
        if (group.flags.any { it.catalogBound }) {
            configureContracts?.invoke()
            configureContracts = null
        }
    }

    public fun overrides(block: OverrideOptions.() -> Unit) {
        storage.block()
    }

    public fun inspector(block: InspectorOptions.() -> Unit) {
        inspector.block()
    }

    public fun compilerPlugin(block: CompilerOptions.() -> Unit) {
        compiler.block()
    }

    internal fun validate(
        owner: String,
        contexts: Set<Context>,
        app: Boolean,
    ) {
        val declarations = mutableMapOf<String, String>()
        val api = mutableSetOf<String>()
        val names = contexts.filterNot { it.kmp }.map { it.name }.toSet()
        require(storage.variants.isEmpty() || app) { "overrides.enableFor requires an Android application" }
        require(names.containsAll(storage.variants)) { "Unknown override variants: ${storage.variants - names}" }
        require(inspector.variants.isEmpty() || app) { "inspector.enableFor requires an Android application" }
        require(names.containsAll(inspector.variants)) { "Unknown inspector variants: ${inspector.variants - names}" }
        for (group in groups) {
            val pkg = group.packageName ?: packageName
            pkg.split('.').forEach(::identifier)
            identifier(group.name)
            require(
                group.name !in
                    setOf(
                        "ConfigReader",
                        "ConfigParam",
                        "FeatureFlag",
                        "ConfigSnapshot",
                        "ConfigGroup",
                        "Policy",
                        "FeaturedKeys",
                        "FeaturedConstant",
                        "Boolean",
                        "Int",
                        "Double",
                        "Long",
                        "String",
                    ),
            ) { "Reserved API name ${group.name}" }
            for (name in listOf(group.name, group.name + "Snapshot")) {
                require(api.add("$pkg.$name")) { "Duplicate API $pkg.$name" }
            }
            for (flag in group.flags) {
                val id = "$owner:$pkg.${group.name}.${flag.name}"
                val previous = declarations.put(flag.key, id)
                require(previous == null) { "Duplicate Featured key '${flag.key}': $previous and $id" }
                flag.validate(contexts)
                val jvmName = flag.name.replaceFirstChar { it.uppercase() }
                require(api.add("jvm:$pkg.${group.name}.get$jvmName")) { "Duplicate JVM property getter for $id" }
                for (symbol in listOf("$pkg.${flag.getter}()", "$pkg.${group.name}.${flag.name}")) {
                    require(api.add(symbol)) { "Duplicate API $symbol" }
                }
            }
        }
    }
}

internal fun identifier(name: String) {
    require(
        name.matches(Regex("[A-Za-z][A-Za-z0-9_]*")) && name !in
            (
                "as break class continue do else false for fun if in interface is null object package " +
                    "return super this throw true try typealias typeof val var when while"
            ).split(" "),
    ) { "Invalid Kotlin identifier '$name'" }
}

public class FlagGroup internal constructor(
    internal val name: String,
) {
    public var packageName: String? = null
    public var visibility: FeaturedVisibility? = null
    internal val flags = mutableListOf<Flag<*>>()

    public operator fun <T : Comparable<T>> String.invoke(
        key: String,
        default: T,
        block: Flag<T>.() -> Unit = {},
    ) {
        val type =
            when (default) {
                is Boolean -> "Boolean"
                is Int -> "Int"
                is Long -> "Long"
                is Double -> "Double"
                is String -> "String"
                else -> error("Unsupported type for $key")
            }
        flags += Flag<T>(this, key, default, type).apply(block)
    }
}

public class Flag<T : Any> internal constructor(
    internal val name: String,
    internal val key: String,
    internal val base: T,
    internal val type: String,
) {
    internal var required = false

    // Inline producer rules are final. Only plain Boolean declarations have a link-time contract.
    internal val catalogBound: Boolean
        get() = base is Boolean && remote == null && policy == null && defaults.isEmpty() && fixed.isEmpty() && policies.isEmpty()
    internal var label: String? = null

    public fun requireConfig() {
        required = true
    }

    public fun description(text: String) {
        require(label == null && text.isNotBlank()) { "Invalid or repeated description for $key" }
        label = text
    }

    internal var remote: String? = null
    internal var policy: Resolver? = null
    internal val defaults = mutableMapOf<Context, T>()
    internal val fixed = mutableMapOf<Context, T>()
    internal val policies = mutableMapOf<Context, Resolver>()
    public var getter: String = name.replaceFirstChar { it.uppercase() }.let { if (base is Boolean) "is${it}Enabled" else "get$it" }

    public fun target(name: String): Target = Target(name)

    public fun remoteKey(key: String) {
        require(remote == null && key.isNotEmpty()) { "Invalid or repeated remoteKey for $name" }
        remote = key
    }

    public fun resolver(value: Resolver) {
        require(policy == null) { "Repeated resolver for $key" }
        policy = value
    }

    public fun defaultFor(
        variant: String,
        value: T,
    ): Unit = defaults.rule(Context(variant, false), value)

    public fun defaultFor(
        target: Target,
        value: T,
    ): Unit = defaults.rule(Context(target.name, true), value)

    public fun forceFor(
        variant: String,
        value: T,
    ): Unit = fixed.rule(Context(variant, false), value)

    public fun forceFor(
        target: Target,
        value: T,
    ): Unit = fixed.rule(Context(target.name, true), value)

    public fun resolverFor(
        variant: String,
        value: Resolver,
    ): Unit = policies.rule(Context(variant, false), value)

    public fun resolverFor(
        target: Target,
        value: Resolver,
    ): Unit = policies.rule(Context(target.name, true), value)

    private fun <V : Any> MutableMap<Context, V>.rule(
        context: Context,
        value: V,
    ) {
        require(put(context, value) == null) { "Duplicate rule for $key at $context" }
    }

    internal fun validate(contexts: Set<Context>) {
        identifier(name)
        identifier(getter)
        require(key.isNotEmpty()) { "Empty key for $name" }
        val conditions = defaults.keys + fixed.keys + policies.keys
        require(!required || catalogBound) { "requireConfig needs a Boolean without inline configuration: $key" }
        require(contexts.containsAll(conditions)) { "Unknown target or variant for $key: ${conditions - contexts}. Available $contexts" }
        require(fixed.keys.none { it in defaults || it in policies }) { "Conflicting forceFor for $key" }
        require((defaults.values + fixed.values + base).none { it is Double && !it.isFinite() }) { "Non-finite default for $key" }
        for (r in policies.values + listOfNotNull(policy)) {
            if (r != Resolver.Standard && r != Resolver.DefaultOnly) {
                require(base is Boolean && remote != null) { "$r requires Boolean and remoteKey for $key" }
            }
        }
    }
}
