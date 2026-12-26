# Persistent QA overrides

Enable only exact Android application variants in the plugin, for example `featured { overrides { enableFor("qaDebug") } }` in an application without profiles. This adds `dev.androidbroadcast.featured:featured-overrides` at the plugin's version (`2.0.0-alpha01` from Central or the [local alpha02 candidate](../docs/specs/2.0-alpha02/integration.md)). Put all references below in the selected QA source set. In a KMP test application select the dependency explicitly at the same version.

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
