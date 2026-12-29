# Featured Inspector

> [Upgrade to 2.0.0-alpha04](../docs/specs/2.0-alpha04/README.md). Use the same version for both plugins and all libraries. Rebuild every module after upgrading.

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
remote key and candidate status. **Not evaluated** means that the resolver skipped this input.
An override masks the automatic result. Its live preview still evaluates the current typed
candidate without the override. A forced value skips both the override and remote lookup.
Generated catalogs also show the Kotlin package, property, getter, output, profile and
decision origin when available. Explicit groups omit unavailable build information.

Open **Tools** to combine search and group selection with favorites, differences from the
selected build default and an automatic candidate status. A remote `false`, zero or empty
string can equal the default while keeping its remote source. **MISSING**, **INVALID**,
**ERROR** and **DISCONNECTED** each have their own count. **UNUSED** is excluded.
Pinning stores the application key only. **Show all with this remote key** switches to an
exact lookup across the catalog. Clearing filters leaves every override intact.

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
**Edit override** offers **Auto** (remove the entry), **On** and **Off**. Both explicit
choices store a value even when it matches the current result.
The editor validates Int and Long ranges and finite Double values. Strings keep whitespace,
line breaks and empty values. If a write fails, the editor keeps the input for a retry.

**Reset override** in the card restores the latest resolved value. **Reset all** shows the
total override count before clearing every connected group, even if a feature is collapsed
or filtered out. Each account resolves the flags again using its own current remote values
and build defaults. For example, a Standard limit with a build default of 30 returns to
30 offline or 70 if that account has an active remote value of 70. File storage persists the
reset in one write. For a single group, use **Tools** → **Filters** and review the
affected keys and count. Undo restores the previous entries. If another account changed
an affected override, review the new state instead. A custom store may complete just some
writes. The inspector names completed keys and leaves the shared state consistent with them.
See the [storage guarantees and headless editor](../featured-overrides/README.md#build-your-own-override-ui).

## Host capabilities

The generated screen accepts an optional `InspectorHost` for the same session. Keep its
identity stable across recompositions. The minimal integration above still works.

```kotlin
import androidx.compose.runtime.remember
import dev.androidbroadcast.featured.inspector.*

val preferences = remember { InspectorPreferences() }
val host = remember(session) {
    InspectorHost(
        session = session,
        providerName = "Checkout QA",
        commands = setOf(InspectorCommand.Refresh),
        historyLimit = 100,
        reports = ReportPolicy(allowValues = setOf("checkout.limit")),
        preferences = preferences,
    )
}
FeatureFlagsDebugScreen(configValues = session.configValues, host = host)
```

Only list commands that this provider supports and that the host authorizes. The inspector
never probes them or collects an SDK update stream. Optionally supply an already observed
`StateFlow<PendingUpdate?>` as `pending`. A null state means no notification.
`PendingUpdate(null)` invalidates the whole catalog. Fetch completion says nothing about
which values changed or whether they are active. **Provider** keeps the initial failure
separate from recovery and shows timing and outcome of the last command started here.
It cancels a running command when the session closes or the screen leaves composition.

**Changes** compares two immutable captures from the open session. A provider with live
values only cannot supply stable snapshots. History defaults to off. A positive limit
(up to 10,000 entries) retains the most recent changes while the screen is mounted,
including source-only, candidate-only and masked changes. Rapid StateFlow updates can
coalesce. The cause stays unknown for unconfirmed or ambiguous transitions. Clear the
history, filter by key or action, or switch accounts to start a fresh view.

**Preview report** captures the selected row once. **Copy** writes the reviewed text
to the clipboard. No report is sent. The default omits values, remote payloads, errors,
descriptions and account identifiers. Restrict metadata with `ReportPolicy(fields = …)`.
The explanation needs the source, candidate and policy fields. Only allow safe keys in
`allowValues`, which also governs preset export. Account changes discard open previews.

## Share overrides

Use **Tools** → **Presets** to save, rename or delete a named set in the host's
`InspectorPreferences`. Names and values stay in memory for the lifetime of those
preferences. To retain favorite keys across restarts, load `favoriteKeys` and supply
`onFavoritesChanged` to persist only those keys.

Version 1 uses JSON `[version, entries]`. Each entry is an application key, Kotlin type
and text value. Every value is a string to retain empty text and the full Long range.

```json
[1,[["checkout.enabled","Boolean","false"],["checkout.limit","Int","0"]]]
```

Export shows the allowlisted subset for review before copying. The payload omits the
preset name, account and provider state. Import accepts at most 256 KiB UTF-8. Invalid
versions, duplicate or unknown keys, changed types, invalid numbers and forced flags
fail before a write. Use **Review import** or supply scanned text as `incomingPreset`
and choose **Review from host**. Only a separate confirmation applies it to the shared
store. Unrelated overrides remain unchanged. The library registers no link handler,
camera permission or automatic import. Keep any host entry point in QA source sets.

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
