# Persistent QA overrides

Enable only exact Android application variants in the plugin, for example `featured { overrides { enableFor("qaDebug") } }` in an application without profiles. This adds `dev.androidbroadcast.featured:featured-overrides` at the plugin's version. Put all references below in the selected QA source set. In a KMP test application select the dependency explicitly at the same version.

```kotlin
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.overrides.*
import example.checkout.CheckoutFlags

class QaSessions(privateDirectory: String) {
    private val shared = FeaturedOverrides(FileOverrideStorage("$privateDirectory/featured.flags"))

    suspend fun open(remote: RemoteConfig): Featured = Featured.create {
        provider(remote)
        overrides(shared)
    }
}

suspend fun checkLimit(session: Featured) {
    val values = session.configValues
    values.override(CheckoutFlags.maxItems, 6)
    check(values[CheckoutFlags.maxItems] == 6)
    values.resetOverride(CheckoutFlags.maxItems)
}
```

Keep one coordinator per file in the application graph and pass it to every account. Android can use `filesDir.absolutePath`. Use an absolute, private, persistent path on iOS and JVM. The built-in file is for a single process. UTF-8 keys and values are hex encoded for round trips and stored without a type schema. This encoding offers no confidentiality. Do not store secrets.

The first open loads all overrides. Failed loads abort creation. A successful write atomically replaces the file and then publishes a new immutable layer to all sessions. The coordinator serializes writes. A failed operation leaves the last published value in place. Setting the current value still creates an override. Reset exposes that account's latest remote value. A forced parameter rejects both operations.

For custom persistence implement `OverrideStorage.load`, `set`, `remove` and `clear`. The store should make each write atomic and throw on failure. Let the coordinator own writes for its lifetime. Direct edits to the underlying file are not observed.

The [inspector](../featured-inspector/README.md) resets active overrides across all its connected groups, regardless of the current filters. A full reset calls `clear()` once. When other groups share the store, file storage writes the remaining entries atomically. Custom storage removes just the selected keys. If a custom removal fails, the coordinator publishes the successful removals and reports the error.

See [the Android debug implementation](../sample/android-app/src/debug/kotlin/dev/androidbroadcast/featured/sample/Debug.kt).

## Build your own override UI

Since alpha04, select `overrideEditor()` in a QA profile to add the writer and a factory for all groups in the output, including internal groups and transitive dependencies. This works without Compose. The [standalone Android consumer](../integration/version-catalog/README.md) runs its editor test with no Inspector dependency.

```kotlin
featured {
    profiles {
        android("debug", profile("development") { overrideEditor() })
        android("release", "production")
    }
}
```

In the debug source set, keep one editor per session. The parameterless extension is generated. With a manually selected catalog construct `OverrideEditor(values, mapOf("Checkout" to CheckoutFlags), allowOverrides = true)` instead.

```kotlin
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.overrides.*

internal suspend fun edit(values: ConfigValues) {
    val editor = values.overrideEditor()
    val banner = editor.rows().single { it.key == "demo.banner" }
    if (!banner.editable) return
    editor.select(banner.key, OverrideChoice.Off)
    editor.set("demo.badge", "true")
    val plan = editor.previewReset("DemoFlags")
    // Display plan.entries and call editor.apply(plan) only after confirmation.
}
```

Render `rows()` immediately and collect `observeRows()` for updates, including masked remote changes. Each row has a group, key, type, text, source, automatic text and source, typed default comparison, candidate status and editability. Use `choice` for Auto, On and Off. `set(key, null)` restores Auto for any type. Read business decisions through the ordinary generated getters.

`preview(mapOf(key to input))` validates the whole set in memory. A plan belongs to one editor and expires when the shared layer changes. Unrelated keys and locked flags survive group reset. After a successful action, `canUndo` indicates a single pending `undo()`. The coordinator rejects conflicting writes to those keys, including a change back to an equal value. Other keys can change independently. Create a fresh editor on account change and discard the old plans.

File storage replaces the entire map atomically. Custom storage must commit each operation atomically or throw before committing it. A failure during a batch publishes all completed operations and reports their keys in `OverrideWriteFailure.appliedKeys`. Re-read the rows and review a new plan before retrying. `OverrideConflict` requests a new review. Persistence across process restarts is known only for the built-in file store.
