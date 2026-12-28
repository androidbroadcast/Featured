# Featured Gradle plugin · 2.0

Apply `dev.androidbroadcast.featured` to each Kotlin library that owns declarations
and `dev.androidbroadcast.featured.application` to the application. The application
marker applies the same generator and enables application wiring even when the app
has zero groups. Use `api` for a library exposing parameters.

## Maven Central · 2.0.0-alpha03

Use `2.0.0-alpha03` for both plugin IDs, the BOM and all Featured libraries.
See the [Android integration and migration guide](../docs/specs/2.0-alpha03/integration.md).
The following module uses local variant rules.

```kotlin
import dev.androidbroadcast.featured.gradle.FeaturedVisibility
import dev.androidbroadcast.featured.gradle.Resolver

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        visibility = FeaturedVisibility.PUBLIC
        "entry"(key = "checkout.entry", default = false) {
            remoteKey("checkout_enabled")
            resolver(Resolver.RemoteRequired)
            forceFor("release", false)
        }
        "limit"(key = "checkout.limit", default = 20) {
            defaultFor("debug", 40)
            getter = "readLimit"
        }
    }
}
```

Here `debug` and `release` are complete variant names of an unflavored Android module. Use the actual variant names in a flavored module. KMP selects `target("jvm")` or another declared Kotlin target. Plain Kotlin/JVM uses base values. Build once to populate `build/generated/featured`. Import generated extensions alongside the group.

## Variant rules

Rules can reference exact variant names even when a build disables those variants in `beforeVariants`. Featured still checks names and conflicting rules. Only enabled variants receive generated sources, dependencies and verification tasks.

### Generated flag API

Use `if (values.isEntryEnabled())` in the feature. Both `values.snapshot()` and
`values.snapshot(CheckoutFlags)` support the same getter. The reference
`CheckoutFlags.entry` is an opaque `FeatureFlag` for overrides and test inputs.
Observe updates with `values.snapshots(CheckoutFlags)`. Only numeric and string
parameters expose a raw value through a parameter or a snapshot property.
Rebuild libraries and apps together when upgrading from earlier alphas.
An active module-local `forceFor` generates a constant getter before the final optimizer runs.
See the [optimization requirements](../docs/specs/2.0/removal.md).

Android applications validate the active runtime graph via `verifyFeaturedKeys<Variant>` before packaging. JVM applications use `verifyFeaturedKeysJvm`. A second declaration of any key fails, including identical declarations. A shared producer reached by two dependency paths counts once. Different keys can read the same remote value.

Use `overrides { enableFor("qaDebug") }` only inside an Android application's `featured` block. Use `compilerPlugin { enabled = false }` to disable IR. Only Kotlin 2.4.21 loads the IR artifact. The IR plugin folds only generated extension calls with an active `forceFor`.

### Distributed catalog

The [producer](../integration/policies/producer/build.gradle.kts) declares Boolean keys in `flags`. A `config` block in the same or another selected module assigns a base mode and complete profile replacements. The [application](../integration/policies/consumer/app/build.gradle.kts) selects an exact profile for each variant via `profiles`. For iOS and Desktop see the [KMP launcher](../integration/policies/consumer/launcher/build.gradle.kts).

A declaration without configuration uses its local default unless marked `requireConfig()`. Inline producer rules and a catalog entry cannot configure the same key. Check `build/featured/<output>/policy.txt` to see which module and profile decided the result.

### Android Inspector (compileSdk 37)

In the Compose application module, select only the variants that need the debug screen.

```kotlin
featured {
    inspector { enableFor("qaDebug") }
}
```

In `src/qaDebug`, import `dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen` and call
`FeatureFlagsDebugScreen(session.configValues)`. The plugin adds both the inspector and override
dependencies. The existing key verification pass records group classes only for selected variants.
`generateFeaturedInspectorQaDebug` links them and the app's own groups into the screen. Libraries
keep their existing visibility and dependencies. See [Featured Inspector](../featured-inspector/README.md).

### Local verification examples

- [Small Android example](../integration/android-quick-start)
- [Applied script and buildSrc classpath](../integration/maven-local/library/featured.gradle.kts)
- [KMP target rules](../integration/maven-local/shared/build.gradle.kts)
- [Verification script](../scripts/check-consumer.py)
