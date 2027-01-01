# Featured Gradle plugin · 2.0

Apply `dev.androidbroadcast.featured` to each library that declares flags, provides a catalog,
or runs isolated tests that read flags from dependencies. Apply
`dev.androidbroadcast.featured.application` to every application, including standalone samples. The application
marker applies the same generator and enables application wiring even when the app
has zero groups. Use `api` for a library exposing parameters.

## Maven Central · 2.0.0-rc01

Use `2.0.0-rc01` for both plugin IDs, the BOM and all Featured libraries.
See the [three-profile guide](../docs/getting-started.md), [public API](../docs/specs/2.0/public-api.md) and [version catalog example](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog).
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

To [export just one decision](../docs/cookbook/export-a-decision.md), keep the group internal
and expose a feature-owned function on `ConfigReader`.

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

Unconfigured declarations use their local defaults. Require a catalog entry for one Boolean
with `requireConfig()` or for all catalog Booleans in a producer with
`featured { requireConfigByDefault() }`. Inline producer rules and a catalog entry cannot
configure the same key. Use `allowModes` inside an application profile to enforce the final
decision, including replacements from dependencies. Inspect `build/featured/<output>/policy.txt`
or [compare two reports](#compare-output-policies).

### Compare output policies

In the [standalone Android example](../integration/version-catalog/README.md),
the [producer](../integration/version-catalog/flags/build.gradle.kts) requires bindings.
The [production profile](../integration/version-catalog/app/build.gradle.kts) accepts
only `FlagMode.FORCED_OFF` for `demo.banner` and `FlagMode.REMOTE` for `demo.rollout`.
Omitting the catalog entry for the rollout fails the build. Leaving the banner
local or forcing it on also fails before packaging.

Build both variants from the example root. The paths in the comparison are
relative to the module that owns the reports.

```sh
./gradlew :app:assembleDebug :app:assembleRelease
./gradlew :app:compareFeaturedPolicies \
  -Pfeatured.before=build/featured/debug/policy.json \
  -Pfeatured.after=build/featured/release/policy.json
```

In `app/build/featured/comparison.txt`, `demo.banner` changes to `force(false)`.
The rollout stays remote and the badge stays local. The report describes the
selected policies. Use the [DEX checks](../docs/releases/2.0.0-rc01/r8.md) to
verify what R8 removed from a minified app.

### Isolated library tests

The test runtime has its own bindings. Use `testImplementation(project(":catalog"))` if a catalog
is otherwise available only to the application. A [reader](../integration/maven-local/reader/build.gradle.kts)
can run `./gradlew :reader:testDebugUnitTest` without any groups of its own.

```kotlin
featured {
    testProfile("production")
    testProfile("development", task = "testDebugUnitTest")
}
```

Either line can be used alone. An exact Gradle task name overrides the module-wide choice.
Use a JVM test task (e.g. `test`, `jvmTest`, `testDebugUnitTest`) or the Native test link task
(e.g. `linkDebugTestIosSimulatorArm64`). This setting belongs to the library running the tests.
Android application tests use their variant's policy. The selection never travels in a published library.

Without a selection, or when a key has no rule for that profile, the base mode applies.
An absent catalog falls back to the declaration default in isolated tests, including for `requireConfig()`.
A profile replaces the entire mode. With `force(false)` as the base and `profile("development") { local() }`,
development tests can set either value using `testConfigValues`. A forced mode still rejects every write.
See the [reader test](../integration/version-catalog/reader/src/test/kotlin/demo/reader/ReaderTest.kt) for a consumer with an isolated development profile.

### Checking shared build logic

The plugin provides an optional check for conventions shared by multiple modules.
An AAR or JAR alone cannot register Gradle tasks on the consumer. Put the Featured plugin on the convention
classpath (e.g. `implementation("dev.androidbroadcast.featured:featured-gradle-plugin:2.0.0-rc01")`
in your build logic) and apply the check to each project covered by the convention.

```kotlin
apply<dev.androidbroadcast.featured.gradle.FeaturedBindingCheckPlugin>()
```

When the normal Featured plugin is missing, the check inspects Android application dependencies before
the variant build and the runtime classpath of each isolated JVM test before execution. An unresolved
policy call reports the output, binding class, caller and required plugin. The check skips empty test
suites. Library assembly still allows unresolved contracts. Projects with Featured already applied
use the normal binding tasks.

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

For a custom QA screen, choose `overrideEditor()` in the output profile. This supplies
the writer and a [generated editor](../featured-overrides/README.md#build-your-own-override-ui)
without requiring Compose.

### Local verification examples

- [Small Android example](../integration/android-quick-start)
- [Applied script and buildSrc classpath](../integration/maven-local/library/featured.gradle.kts)
- [KMP target rules](../integration/maven-local/shared/build.gradle.kts)
- [Verification script](../scripts/check-consumer.py)
