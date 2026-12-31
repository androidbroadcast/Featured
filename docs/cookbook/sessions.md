# Changing accounts with a shared provider

[SessionConfig](../../sample/shared/src/commonTest/kotlin/session/SessionConfig.kt) ·
[Tests and fake storage](../../sample/shared/src/commonTest/kotlin/session/SessionConfigTest.kt) ·
[Offline startup](offline.md)

The host owns the login, disk and request lifetime. Use a new opaque ID for **each
login**, even if the same person signs in twice. Only a restored, still valid login
can reuse the persisted ID. Keep the durable authentication state separate from the
remote cache. The application must revoke the old login there before clearing the cache.

## Pick the lifetime

For a single account without shared readers, create a provider and a new `Featured`
per login. Close the old container, replace the UI's reader and use separate storage
namespaces. A late writer can still reach disk. Never reuse a namespace and arrange
cleanup after writers finish. Closing a container does not cancel application-owned
requests or invalidate files.

For multiple readers that must keep seeing application-wide values, keep one
`SessionConfig`. It copies the application values once and overlays only the current
login's values. Construct **one** adapter for this store. The sample uses a complete
response. A missing decision reveals the application policy. Check the identity, schema
and freshness of stored data in the host adapter. Returning no record selects the
application values, including on an offline launch without a matching login.

```kotlin
val source = SessionConfig(applicationValues, auth.restoredLogin, disk, server::request)
val first = Featured.create { provider(source) }
val second = Featured.create { provider(source) }
val live = second.configValues
try {
    first.refresh() // Both containers now read the same active provider version.
    auth.revoke(loginA) // Durable invalidation, including after process death.
    source.reset(loginA)
    source.start(loginB) // New durable ID from the host, no session values yet.
    val result = second.refresh() // Check Failure, NoChanges or Success.
    val enabled = live.isNewCheckoutEnabled()
} finally {
    first.close()
    second.close()
}
```

Serialize login transitions in an application-owned scope. Finish reset before
activating the next login. A single refresh updates both containers. Each synchronous
read uses the current immutable publication. Collect `live.snapshots(CheckoutFlags)`
for a stream of group decisions. A previously captured snapshot stays fixed, so
discard account-specific snapshots, UI state and queued work at logout. Collectors
can conflate transitions. Reset does not wait for UI rendering.

## What completion guarantees

- A request takes a ticket under a mutex, then does its I/O outside the lock. The
  latest **started** request wins, even if it fails. Before replacing the record
  and publishing, check both the ticket and the login under that same mutex.
  Obsolete successes return `NoChanges` without a write. This also applies when
  the request read a stale value from a cache. Cancelling I/O is optional for safety.
- A write that already entered its commit finishes before reset can proceed.
  Atomic replacement and publication share a non-cancellable critical section.
  A failed replacement keeps the last committed version. A failed fetch never
  publishes a partial response. Use bounded storage operations.
- Once entered, reset runs to completion even if the caller is cancelled. It
  invalidates the ticket, publishes the application fallback, then conditionally
  deletes this login's record. On success no obsolete write can repopulate it.
  An already cancelled coroutine might never start the call. Launch the transition
  in an owner that outlives the screen and await its result.
- Deletion errors propagate to the host. The fallback stays active. Report the
  error and retry deletion by ID. A later retry cannot delete the next login.
  After a crash or deletion failure the old file can still exist, but the
  authenticated login ID no longer matches. Reusing an ID or trusting the cache
  as an identity source would invalidate this guarantee.
- This is a single-process recipe. Multiple writers in different processes need
  a transactional generation check in the shared store. A debug override is a
  separate layer. The example preserves an unrelated title override. Clear or
  namespace sensitive QA entries separately. Keep QA dependencies out of production.

## Reproduce

```sh
./gradlew :sample:shared:jvmTest --tests '*SessionConfigTest'
# Apple Silicon with Xcode
./gradlew :sample:shared:iosSimulatorArm64Test
```

The KMP tests suspend at explicit barriers. They finish A last after B commits,
resume a stale cache read, cancel a reset behind a write, fail deletion, retry
it against a new login and reopen the same store offline. They also check two
readers, an observer, the application fallback and a shared QA override.
