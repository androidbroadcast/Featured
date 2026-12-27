# Featured Gradle plugin · 2.0

Apply `dev.androidbroadcast.featured` to each Kotlin library that owns declarations
and `dev.androidbroadcast.featured.application` to the application. The application
marker applies the same generator and enables application wiring even when the app
has zero groups. Use `api` for a library exposing parameters.

## Published alpha01 · Maven Central

Use `2.0.0-alpha01` for both plugin IDs and `dev.androidbroadcast.featured:featured-core:2.0.0-alpha01`.
See the [published quick start and integration guide](../docs/specs/2.0-alpha01/07-integration.md).
This declaration works with alpha01 and the local candidate:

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

## Local alpha02 candidate · Maven Local

Use `2.0.0-alpha02` for both plugin IDs, `dev.androidbroadcast.featured:featured-core:2.0.0-alpha02`
and all other Featured artifacts. This candidate is not on Maven Central. Follow the
[local publication, repository filters and migration steps](../docs/specs/2.0-alpha02/integration.md).

Rules can reference exact variant names even when a build disables those variants in `beforeVariants`. Featured still checks names and conflicting rules. Only enabled variants receive generated sources, dependencies and verification tasks.

### Generated flag API

Use `if (values.isEntryEnabled())` in the feature. Both `values.snapshot()` and
`values.snapshot(CheckoutFlags)` support the same getter. The reference
`CheckoutFlags.entry` is an opaque `FeatureFlag` for overrides and test inputs.
Observe updates with `values.snapshots(CheckoutFlags)`. Only numeric and string
parameters expose a raw value through a parameter or a snapshot property.
Rebuild libraries and apps together when upgrading from alpha01.
An active module-local `forceFor` generates a constant getter before the final optimizer runs.
See the [optimization requirements](../docs/specs/2.0/removal.md).

Android applications validate the active runtime graph via `verifyFeaturedKeys<Variant>` before packaging. JVM applications use `verifyFeaturedKeysJvm`. A second declaration of any key fails, including identical declarations. A shared producer reached by two dependency paths counts once. Different keys can read the same remote value.

Use `overrides { enableFor("qaDebug") }` only inside an Android application's `featured` block without profiles. Use `compilerPlugin { enabled = false }` to disable IR. Only Kotlin 2.4.21 loads the IR artifact. The IR plugin folds only generated extension calls with an active `forceFor`.

### Application profiles

In the [feature](../integration/policies/producer/build.gradle.kts), import
`dev.androidbroadcast.featured.gradle.FlagCategory` and add `category(FlagCategory.Experimental)`
to the Boolean declaration. Leave out `forceFor`, `defaultFor` and `resolverFor`.
Rebuild the library once with the matching plugin and runtime. It can then serve
multiple products without knowing their variants.

Use `dev.androidbroadcast.featured.application` in the [Android application](../integration/policies/consumer/app/build.gradle.kts)
or [KMP launcher](../integration/policies/consumer/launcher/build.gradle.kts).
For an unflavored Android application with a single category, use the following configuration.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

featured {
    policies {
        val qa = profile("qa") {
            policy(FlagCategory.Experimental) { dynamic() }
            overrides()
        }
        val production = profile("production") {
            policy(FlagCategory.Experimental) { force(false) }
        }
        android("debug", qa)
        android("release", production)
    }
}
```

Each active output needs a profile and every Boolean in its selected graph needs
a category and an explicit policy. A disabled Android variant may keep its binding.
Use `ios(target, frameworkName, profile)` for each framework. Bind both `desktop("local", qa)`
and `desktop("distribution", production)` in a Desktop launcher. Use `inspector()`
and `overrides()` only in QA profiles. See the [DSL](../docs/specs/2.0/dsl.md)
for typed exceptions in `src/featured/<profile>/Rules.kt`. Check
`build/featured/<output>/policy.txt` to see how each flag was resolved.

These policies work with either IR setting. The final optimizer must see the
library code and its application binding together. Run the
[binary checks](../docs/specs/2.0/removal.md#проверка-готовой-библиотеки) to verify removal.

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

### Local candidate examples

- [Small Android example](../integration/android-quick-start)
- [Applied script and buildSrc classpath](../integration/maven-local/library/featured.gradle.kts)
- [KMP target rules](../integration/maven-local/shared/build.gradle.kts)
- [Verification script](../scripts/check-consumer.py)
