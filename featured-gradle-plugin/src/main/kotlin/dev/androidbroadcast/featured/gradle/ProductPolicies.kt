package dev.androidbroadcast.featured.gradle

/** Categories have no implicit behavior. Each product explicitly resolves the ones it uses. */
public enum class FlagCategory { Experimental, Rollout }

internal enum class Decision(
    val code: Int,
) {
    DYNAMIC(-1),
    OFF(0),
    ON(1),
}

@DslMarker
public annotation class FeaturedPolicyDsl

@FeaturedPolicyDsl
public class FlagDecision internal constructor() {
    internal var result: Decision? = null
        private set

    public fun dynamic(): Unit = choose(Decision.DYNAMIC)

    public fun force(value: Boolean): Unit = choose(if (value) Decision.ON else Decision.OFF)

    private fun choose(value: Decision) {
        require(result == null) { "Choose exactly one of dynamic() or force(Boolean)" }
        result = value
    }
}

@FeaturedPolicyDsl
public class ProductProfile internal constructor(
    internal val name: String,
) {
    internal val decisions = mutableMapOf<FlagCategory, Decision>()
    internal var rulesModel: FeaturedRulesModel? = null
    internal var enableOverrides = false
        private set
    internal var enableInspector = false
        private set

    public fun policy(
        category: FlagCategory,
        action: FlagDecision.() -> Unit,
    ) {
        require(category !in decisions) { "Repeated $category policy in profile '$name'" }
        decisions[category] = requireNotNull(FlagDecision().apply(action).result) { "Missing decision for $name/$category" }
    }

    public fun overrides() {
        require(!enableOverrides) { "Repeated overrides() in profile '$name'" }
        enableOverrides = true
    }

    public fun inspector() {
        require(!enableInspector) { "Repeated inspector() in profile '$name'" }
        enableInspector = true
    }
}

@FeaturedPolicyDsl
public class ProductPolicies internal constructor() {
    private val profiles = mutableMapOf<String, ProductProfile>()
    internal val android = mutableMapOf<String, ProductProfile>()
    internal val ios = mutableMapOf<Pair<String, String>, ProductProfile>()
    internal val desktop = mutableMapOf<String, ProductProfile>()

    public fun profile(
        name: String,
        block: ProductProfile.() -> Unit,
    ): ProductProfile {
        require(name.matches(Regex("[a-z][A-Za-z0-9_]*"))) { "Invalid Featured profile '$name'" }
        require(name !in profiles) { "Duplicate Featured profile '$name'" }
        return ProductProfile(name).apply(block).also { profiles[name] = it }
    }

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
        require(android.isNotEmpty() || ios.isNotEmpty() || desktop.isNotEmpty()) { "No output bound in featured.policies" }
        require(variants.containsAll(android.keys)) { "Unknown Android variants: ${android.keys - variants}" }
        require(binaries.containsAll(ios.keys)) { "Unknown iOS binaries: ${ios.keys - binaries}" }
        require(desktop.isEmpty() || hasDesktop) { "desktop() requires a JVM target" }
        if (desktop.isNotEmpty()) {
            require(desktop.keys.containsAll(listOf("local", "distribution"))) { "Bind both desktop local and distribution" }
        }
    }
}
