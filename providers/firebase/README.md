# Firebase Remote Config for Android

For Maven Central alpha01, add `dev.androidbroadcast.featured:featured-firebase-provider:2.0.0-alpha01` to an Android app with an existing Firebase configuration. Use `2.0.0-alpha02` for the provider and all other Featured dependencies when testing the [local alpha02 candidate](../../docs/specs/2.0-alpha02/integration.md). Use the same adapter instance for all sessions that share an SDK instance.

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

In the alpha02 candidate, cancelling the caller stops its wait immediately. Once the SDK has accepted an activation, its completion callback still captures and publishes the full map on success. A concurrent reload or another activation waits for that callback, even if the caller cancelled. Fetches remain independent. A failed SDK task or failed capture leaves the last published map intact. Use `reloadActive()` to reimport SDK state after a capture failure.

The alpha02 candidate coalesces pending notifications separately for each collector. A slow collector receives the union of up to 256 distinct remote keys in one batch. Beyond that limit, `PendingUpdate.keys == null` means the whole source may have changed. Treat it as relevant to every key. After delivery, the next batch tracks individual keys again. A notification never requests a fetch or activation from Featured.

## Reproduce the checks

```sh
./gradlew :providers:firebase:testDebugUnitTest :providers:firebase:koverVerify
./gradlew :providers:firebase:assembleDebugAndroidTest
```

Run [OfflineFirebaseSdkTest](src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt) with an Android instrumentation runner on API 23 or later. This standalone test APK has no INTERNET permission. It feeds the SDK's **test-only fetched cache** with the supplied [fixtures](../../docs/specs/2.0-alpha01/fixtures). Only the test depends on SDK cache internals. The production adapter uses public SDK calls. The SDK test covers activation, cached/default origin, snapshots, external reload and cancellation racing activation. The unit tests control task completion with `TaskCompletionSource` to force cancellation before the SDK finishes. They also cover cancellation while queued, fetch, initialization, slow listeners and listener removal.

## Opt-in verification with a test project

Follow the [Android Remote Config runbook](../../docs/specs/2.0-alpha02/firebase-live.md) for the four test parameters, manual publishes and expected checkpoints. The [standalone probe](../../integration/firebase-live) runs only on an explicitly selected device. Its online build reads the designated test project. A second build without INTERNET checks the same SDK cache after a process restart. The script never publishes a template.

```sh
python3 scripts/check-firebase-live.py --build-only
python3 scripts/check-firebase-live.py --rehearse --device "$SERIAL"
# Only after preparing the test project and manually publishing A
python3 scripts/check-firebase-live.py --live --device "$SERIAL" --project "$PROJECT_ID" --config "$CLIENT_FILE"
```

Keep the Android client file outside the repository. The live test prompts for B and C in sequence. Only `LIVE PASS` verifies the server exchange. Rehearsal exercises local SDK activation and restart with staged values and synthetic pending events.
