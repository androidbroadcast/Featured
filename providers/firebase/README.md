# Firebase Remote Config for Android

Add `dev.androidbroadcast.featured:featured-firebase-provider:2.0.0-alpha01` to an Android app with an existing Firebase configuration. Use the same adapter instance for all sessions that share an SDK instance.

```kotlin
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider

suspend fun open(adapter: FirebaseConfigValueProvider): Featured =
    Featured.create { provider(adapter) }

fun adapterFor(sdk: FirebaseRemoteConfig) = FirebaseConfigValueProvider(sdk)
```

1. Opening calls `ensureInitialized().await()` then copies `getAll()` on the IO dispatcher. Only `VALUE_SOURCE_REMOTE` entries enter the map. Static and SDK defaults are absent candidates. Reading strings preserves invalid numeric input for the core decoder.
2. `session.fetch()` delegates to the SDK and leaves the published map untouched. `session.activate()` waits for SDK activation and copies a complete active map under the adapter's publication lock. An explicit false from the SDK gives `NoChanges`. `session.refresh()` performs both steps. Network requests are not serialized by Featured.
3. Collecting `session.updates` registers a real-time SDK listener. It emits pending remote keys. Decide when to call `activate()` in the app. Cancellation removes the listener. Listener errors terminate that collection. SDK initialization, listeners and fetch may involve the SDK's own network traffic.
4. Route activations through one adapter. After a coordinated external activation, call `adapter.reloadActive()`. The adapter cannot synchronize an arbitrary concurrent external SDK write. Closing Featured leaves the Firebase instance owned by the app. Snapshots read the retained map.
5. Check `session.initializationError` and `UpdateResult.Failure`. A failed update alone leaves active memory untouched. In the published alpha01, cancellation can leave an SDK activation running past a reload.

On the development branch, cancelling the caller stops its wait immediately. Once the SDK has accepted an activation, its completion callback still captures and publishes the full map on success. A concurrent reload or another activation waits for that callback, even if the caller cancelled. Fetches remain independent. A failed SDK task or failed capture leaves the last published map intact. Use `reloadActive()` to reimport SDK state after a capture failure.

The development branch coalesces pending notifications separately for each collector. A slow collector receives the union of up to 256 distinct remote keys in one batch. Beyond that limit, `PendingUpdate.keys == null` means the whole source may have changed. Treat it as relevant to every key. After delivery, the next batch tracks individual keys again. A notification never requests a fetch or activation from Featured.

## Reproduce the checks

```sh
./gradlew :providers:firebase:testDebugUnitTest :providers:firebase:koverVerify
./gradlew :providers:firebase:assembleDebugAndroidTest
```

Run [OfflineFirebaseSdkTest](src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt) with an Android instrumentation runner on API 23 or later. This standalone test APK has no INTERNET permission. It feeds the SDK's **test-only fetched cache** with the supplied [fixtures](../../docs/specs/2.0-alpha01/fixtures). Only the test depends on SDK cache internals. The production adapter uses public SDK calls. The SDK test covers activation, cached/default origin, snapshots, external reload and cancellation racing activation. The unit tests control task completion with `TaskCompletionSource` to force cancellation before the SDK finishes. They also cover cancellation while queued, fetch, initialization, slow listeners and listener removal.

For an optional live check use an already configured test installation with approved data. Observe `initializationError`, read before refresh, collect `updates`, fetch, compare with the old snapshot, activate and inspect the new source. Compare only with the values already present in that environment. Keep credentials and project configuration outside this repository. No server template upload is part of the test. The acceptance report records the live check separately.
