package dev.androidbroadcast.featured.gradle

internal enum class Decision(
    val code: Int,
) {
    DYNAMIC(-1),
    OFF(0),
    ON(1),
}

@DslMarker
public annotation class FeaturedPolicyDsl

/** Effective catalog modes. A DefaultOnly resolver cannot use a remote candidate. */
public enum class FlagMode { LOCAL, REMOTE, FORCED_ON, FORCED_OFF }

internal fun validateProfileName(name: String) {
    require(name.matches(Regex("[a-z][A-Za-z0-9_]*"))) { "Invalid Featured profile '$name'" }
}

@FeaturedPolicyDsl
public class ProductProfile internal constructor(
    internal val name: String,
) {
    private var explicitOverrides = false
    internal val enableOverrides: Boolean get() = explicitOverrides || enableEditor
    internal var enableInspector = false
        private set
    internal var enableEditor = false
        private set
    internal val allowed = mutableMapOf<String, List<FlagMode>>()

    /** The default rule for all catalog Booleans selected for this profile. */
    public fun allowModes(vararg modes: FlagMode) {
        rule("", modes)
    }

    /** Replace the profile rule for one key. The key must be present in each selected output. */
    public fun allowModes(
        key: String,
        vararg modes: FlagMode,
    ) {
        require(key.isNotBlank()) { "Expected a Featured key" }
        rule(key, modes)
    }

    private fun rule(
        key: String,
        modes: Array<out FlagMode>,
    ) {
        require(modes.isNotEmpty()) { "Empty allowModes in profile '$name'" }
        require(key !in allowed) { "Repeated allowModes for ${key.ifEmpty { "all keys" }} in profile '$name'" }
        allowed[key] = modes.distinct().sorted()
    }

    public fun overrides() {
        require(!explicitOverrides) { "Repeated overrides() in profile '$name'" }
        explicitOverrides = true
    }

    /** Generate a QA editor factory and discover the selected groups without requiring Compose. */
    public fun overrideEditor() {
        require(!enableEditor) { "Repeated overrideEditor() in profile '$name'" }
        enableEditor = true
    }

    public fun inspector() {
        require(!enableInspector) { "Repeated inspector() in profile '$name'" }
        enableInspector = true
    }
}

@FeaturedPolicyDsl
public class ProductPolicies internal constructor() {
    internal val profileNames get() = profiles.keys.toSet()
    private val profiles = mutableMapOf<String, ProductProfile>()
    internal val android = mutableMapOf<String, ProductProfile>()
    internal val ios = mutableMapOf<Pair<String, String>, ProductProfile>()
    internal val desktop = mutableMapOf<String, ProductProfile>()

    public fun profile(
        name: String,
        block: ProductProfile.() -> Unit,
    ): ProductProfile {
        validateProfileName(name)
        require(name !in profiles) { "Duplicate Featured profile '$name'" }
        return ProductProfile(name).apply(block).also { profiles[name] = it }
    }

    private fun named(name: String): ProductProfile = profiles[name] ?: profile(name) {}

    public fun android(
        variant: String,
        name: String,
    ): Unit = android(variant, named(name))

    public fun ios(
        target: String,
        binary: String,
        name: String,
    ): Unit = ios(target, binary, named(name))

    public fun desktop(
        output: String,
        name: String,
    ): Unit = desktop(output, named(name))

    public fun android(
        variant: String,
        profile: ProductProfile,
    ): Unit = bind(android, variant, profile)

    public fun ios(
        target: String,
        binary: String,
        profile: ProductProfile,
    ): Unit = bind(ios, target to binary, profile)

    public fun desktop(
        output: String,
        profile: ProductProfile,
    ) {
        require(output == "local" || output == "distribution") { "Unknown desktop output '$output'" }
        bind(desktop, output, profile)
    }

    private fun <T> bind(
        bindings: MutableMap<T, ProductProfile>,
        output: T,
        profile: ProductProfile,
    ) {
        require(profiles[profile.name] === profile) { "Profile '${profile.name}' belongs to another product" }
        require(output !in bindings) { "Duplicate Featured policy for $output" }
        bindings[output] = profile
    }

    internal fun validate(
        variants: Set<String>,
        binaries: Set<Pair<String, String>>,
        hasDesktop: Boolean,
    ) {
        require(android.isNotEmpty() || ios.isNotEmpty() || desktop.isNotEmpty()) { "No output bound in featured.profiles" }
        require(variants.containsAll(android.keys)) { "Unknown Android variants: ${android.keys - variants}" }
        require(binaries.containsAll(ios.keys)) { "Unknown iOS binaries: ${ios.keys - binaries}" }
        require(desktop.isEmpty() || hasDesktop) { "desktop() requires a JVM target" }
        if (desktop.isNotEmpty()) {
            require(desktop.keys.containsAll(listOf("local", "distribution"))) { "Bind both desktop local and distribution" }
        }
    }
}
