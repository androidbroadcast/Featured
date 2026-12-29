# Featured Inspector

> [Set up the Android screen with 2.0.0-alpha03](../docs/specs/2.0-alpha03/integration.md). Use the same version for both plugins and all libraries. Rebuild every module after upgrading.

Featured Inspector is a Compose Multiplatform screen for Android, iOS and JVM/Desktop.
In [Checkout lab](../sample/README.md), open **Inspect feature flags** in a debug build.
The list and the selected flag follow the same live session. Opening the inspector,
searching and changing an override send no remote requests.

<img src="../sample/inspector-android.png" width="230" alt="Feature groups on Android"> <img src="../sample/inspector.png" width="230" alt="Feature groups on iOS"> <img src="../sample/flag-details.png" width="230" alt="Details for the checkout limit on iOS">

## Find a flag

Each feature section corresponds to a Gradle `flags("…")` group. Each application key appears
once, with its current value and source. Collapse sections or choose a group under
**All features**. **Overrides only** works together with the feature and search filters.
Filtering reveals matches in collapsed groups. Clearing the filters restores the sections.

Search ignores case. Each word must match the group, application key, remote key, type,
resolver or available declaration metadata. Try `checkout int`, `size`, `getMaxItems` or
`experimental` in the sample.

Select a row to open its details. On a wide screen the card opens beside the list.
The card shows the full value, source, type, group, build and base defaults, effective resolver,
remote key and candidate status. **Not evaluated** means resolution skipped the remote value,
for example because a local override was active. Generated catalogs also show the Kotlin
package, property, getter and optional description when the producer supplies a schema.

## Application profiles

Select `inspector()` in an [application profile](../docs/specs/2.0/dsl.md) to generate a
read-only screen. It shows existing overrides even when the session already has a writer.
For editing, add `overrides()` to that same profile and install a shared store on the session.
Without both, the generated screen offers no editing or reset controls.
The profile controls the generated UI. Applications that explicitly add the write API or
build their own screen remain responsible for their own access decisions.

Desktop local launchers include groups from debug-only dependencies. On iOS only the
generated catalog can reference internal groups in other modules. Application QA code
retains the same visibility rules as the rest of the application.

## Android app

In a Compose-enabled app, apply `dev.androidbroadcast.featured.application` and select the
exact Android variants that should include the inspector. Use matching builds of the plugin
and libraries. Compose UI requires compileSdk 37 and AGP 9.1 or later. The minimum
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

## Edge-to-edge on mobile

Give the screen the full window. The inspector paints its background behind the system bars,
respects the top and side insets, and leaves room to scroll the last row above the navigation
bar. It handles keyboard insets and can show [matches beside the search field](../sample/inspector-landscape.png)
when the landscape keyboard leaves little vertical space.
If the host already applies inset padding, consume those insets so Compose counts them once.

- On [Android](../sample/android-app/src/debug/kotlin/dev/androidbroadcast/featured/sample/Debug.kt),
  enable edge-to-edge on the activity. A full-screen Compose dialog has its own window.
  Set `usePlatformDefaultWidth = false` and `decorFitsSystemWindows = false` on the dialog.
  The sample [window theme](../sample/android-app/src/main/res/values/styles.xml) uses dark icons
  on a light surface. On API 24–26 it keeps a translucent backing for white navigation icons.
- On [iOS](../sample/ios-app/src/iosDebug/kotlin/dev/androidbroadcast/featured/DebugViewController.kt),
  extend the Compose host into the safe area. The full-screen dialog sets `usePlatformDefaultWidth`,
  `usePlatformInsets` and `useSoftwareKeyboardInset` to `false` and uses a transparent scrim.

## Editing values

For edits, configure the session with `overrides(installationOverrides)` at creation. Use one
application-scoped `FeaturedOverrides` instance per store, shared by every account. Where the Gradle
plugin does not add overrides, declare `featured-overrides` at the same version. With no store, the
screen opens in read-only mode. Forced flags are read-only even with a store attached.
See the [alpha03 setup and migration guide](../docs/specs/2.0-alpha03/integration.md).

Use the switch to change a Boolean or the pencil to edit a number or string. In the card,
**Edit override** lets you explicitly pin either Boolean value, including the current one.
The editor validates Int and Long ranges and finite Double values. Strings keep whitespace,
line breaks and empty values. If a write fails, the editor keeps the input for a retry.

**Reset override** in the card restores the latest resolved value. **Reset all** shows the
total override count before clearing every connected group, even if a feature is collapsed
or filtered out. Each account resolves the flags again using its own current remote values
and build defaults. For example, a Standard limit with a build default of 30 returns to
30 offline or 70 if that account has an active remote value of 70. File storage persists the
reset in one write.

## Explicit groups

The Compose Multiplatform overload accepts a map for custom sections, a subset of flags or
a host outside the Android app plugin, such as iOS or Desktop. Add `featured-inspector` to the
internal application's dependencies and pass the groups visible to that source set.
The map keys become feature labels. This overload uses runtime diagnostics only.

```kotlin
FeatureFlagsDebugScreen(
    configValues = session.configValues,
    groups = mapOf("Checkout" to CheckoutFlags, "Promotions" to PromotionsFlags),
)
```

This screen uses the Featured 2.x session API. For projects still using the 1.x API, see
[featured-debug-ui](../featured-debug-ui/README.md).
