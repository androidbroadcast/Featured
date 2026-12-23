# Featured Inspector

The alpha02 inspector is a Compose Multiplatform screen for Android, iOS and JVM/Desktop. It shows
the effective value and its source, the build and base defaults, and the remote key and candidate
status when applicable. It updates as the active session changes. Opening or using it sends no
remote requests.

## Application profiles

Select `inspector()` in an [application profile](../docs/specs/2.0/dsl.md) to generate a
read-only screen. It shows existing overrides even when the session already has a writer.
For editing, add `overrides()` to that same profile and install a shared store on the session.
Without both, the generated screen offers no edit, row reset or bulk reset controls.
The profile controls the generated UI. Applications that explicitly add the write API or
build their own screen remain responsible for their own access decisions.

Desktop local launchers include groups from debug-only dependencies. On iOS only the
generated catalog can reference internal groups in other modules. Application QA code
retains the same visibility rules as the rest of the application.

## Android app

In a Compose-enabled app, apply `dev.androidbroadcast.featured.application` and select the
exact Android variants that should include the inspector. Use the same alpha02 build of the
plugin and libraries. Compose UI requires compileSdk 37 and AGP 9.1 or later. The minimum
Android API level is 23.

```kotlin
featured {
    inspector { enableFor("debug") }
}
```

For flavors, use complete names such as `enableFor("qaDebug", "demoDebug")`. The plugin adds
`featured-inspector` and `featured-overrides` and generates a screen overload in each selected
variant. Open it from a developer menu in the corresponding source set, such as `src/debug`.

```kotlin
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen

FeatureFlagsDebugScreen(configValues = session.configValues)
```

The screen includes the app's own groups and every Featured group in the selected runtime graph,
including internal groups, transitive AARs, JVM JARs and the Android target of KMP libraries.
Each section uses the group name. Groups with the same name show their full package names.
The generated code reads the original objects, so the selected library's defaults, policies and
forced values apply. A rebuild picks up added and removed groups.

The inspector is opt-in. Other variants still check key uniqueness and skip inspector generation.
Use `overrides { enableFor("qaDebug") }` on its own for variants that only need the override API.
Checkout lab uses a [shared debug profile](../sample/build-logic/src/main/kotlin/sample/CheckoutPolicies.kt)
and [one debug screen](../sample/debug/kotlin/dev/androidbroadcast/featured/DebugSampleApp.kt) on Android, iOS and Desktop.

## Editing values

For edits, configure the session with `overrides(installationOverrides)` at creation. Use one
application-scoped `FeaturedOverrides` instance per store, shared by every account. Where the Gradle
plugin does not add overrides, declare `featured-overrides` at the same version. With no store, the
screen opens in read-only mode. Forced flags are read-only even with a store attached.
See the [override installation example](../docs/specs/2.0-alpha01/07-integration.md).

Search matches the section label, application key and remote key. Use **Overrides only** to show
local overrides. Resetting an override restores normal resolution for that flag. **Reset all**
clears overrides in the connected groups, including rows hidden by search. The inspector leaves
override persistence and account sharing to the configured store.

## Explicit groups

The Compose Multiplatform overload accepts a map for custom sections, a subset of flags or
a host outside the Android app plugin, such as iOS or Desktop. Add `featured-inspector` to the
internal application's dependencies and pass the groups visible to that source set.

```kotlin
FeatureFlagsDebugScreen(
    configValues = session.configValues,
    groups = mapOf("Checkout" to CheckoutFlags, "Promotions" to PromotionsFlags),
)
```

This screen uses the Featured 2.x session API. For projects still using the 1.x API, see
[featured-debug-ui](../featured-debug-ui/README.md).
