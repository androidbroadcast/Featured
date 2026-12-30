# Remote flags after an offline restart

[Runnable provider](../../sample/shared/src/commonTest/kotlin/offline/OfflineConfig.kt) ·
[Tests and fake storage](../../sample/shared/src/commonTest/kotlin/offline/OfflineConfigTest.kt) ·
[Flag declaration](../../sample/feature-checkout/build.gradle.kts)

The checkout flag uses the remote key `checkout_enabled` and `Resolver.RemoteRequired`
in the base profile. An absent value keeps the feature off. A production profile with
`force(false)` ignores every remote value, including a restored confirmation.

## Pick a launch policy

The application decides which server response it can trust for **one context**.
For multiple logins, follow the [account change recipe](sessions.md) before sharing a store.
The storage adapter atomically replaces a record containing a nullable Boolean and
its validity bound. In a real adapter validate the schema, source and validity bound
before returning a record. Report an unreadable or corrupt record as an error.

```kotlin
val remote = OfflineConfig(
    store = disk,
    acceptOnLaunch = { record -> allowReuse && record.validUntil > now() },
    request = server::request,
)
val session = Featured.create { provider(remote) }
val enabled = session.configValues.isNewCheckoutEnabled()
val result = session.refresh() // The host chooses when to contact the server.
```

| Event | Fresh confirmation required on each launch | Reuse a still valid confirmation |
|---|---|---|
| First launch, empty or expired cache | Off | Off |
| Restart with a valid positive confirmation | Off | On, from the remote provider |
| Failed fetch | Keep this launch's last active value | Keep this launch's last active value |
| Unreadable or corrupt record | Off, inspect `initializationError` | Off, inspect `initializationError` |
| Later successful replacement | Persist, then publish | Persist, then publish |

The example checks age at launch. For an expiry during the same process, the host
must arrange a new publication at that boundary. Featured schedules no timer.
For sensitive flags, choose a fresh confirmation and enforce authorization on the server.

## What readers see

1. While preparing the real session, a local-only bootstrap can render the cold value.
   The opening call to `Featured.create` suspends until `initialize()` returns or reports
   its error. No synchronous getter blocks on disk or triggers a fetch.
2. A successful response replaces the complete record. An explicit `false` is a remote
   decision (`Source.REMOTE`, `CandidateStatus.PRESENT`). Omission clears an old
   positive and resolves to false (`Source.COMBINED`, `CandidateStatus.MISSING`).
   A patch protocol would need to merge the patch into the preceding complete record
   before persistence. An omitted patch field by itself cannot revoke a confirmation.
3. Keep the same `ConfigValues` for live reads. Collect `values.snapshots(CheckoutFlags)`
   and call `it.isNewCheckoutEnabled()` inside the collector. A captured snapshot stays
   fixed. A source change with an equal effective value need not emit a new snapshot.
4. Close the session when done. A new process constructs a new provider and session.
   The example uses a test-only, read-only `OverrideEditor` to assert the source. It never
   writes a QA override. Production uses just core and the generated getter.

The sample serializes this single source's refreshes. Cancellation before the commit
leaves disk and memory unchanged. Once the write begins, the provider finishes the
atomic write and publishes the same response, or reports the storage failure and
keeps the previous state. If the process dies between those steps, the next launch
reads the committed record under its own policy.

## Reproduce

```sh
./gradlew :sample:shared:jvmTest --tests '*OfflineConfigTest'
# On Apple Silicon with Xcode
./gradlew :sample:shared:iosSimulatorArm64Test
```

Both tasks run in [CI](../../.github/workflows/ci.yml). The tests use fixed timestamps,
an in-memory fake disk, a fake server and coroutine test scheduling. They require no
credentials, real requests or wall-clock sleeps. Gradle can use `--offline` once the
build dependencies have been downloaded.
