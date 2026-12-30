# Runtime consistency review for 2.0

A provider owns its I/O. It publishes one new immutable version for each activation.
A shared override coordinator publishes a whole layer. The reader samples both at
one point in time and retries if the layer changes while reading the remote version.
A snapshot keeps that frame after the session closes. Two separate live reads may
straddle a publication. Use a snapshot for a decision spanning multiple fields.

## Findings

| Report | Applicability and regression evidence |
|---|---|
| [#356](https://github.com/androidbroadcast/Featured/issues/356) | The legacy initial read followed by a replay-free subscription can miss a write. The 2.0 reader subscribes to state before reading. [RuntimeTest](../../../core/src/commonTest/kotlin/dev/androidbroadcast/featured/RuntimeTest.kt) publishes during the first read, checks both values and verifies detachment on close. It also replaces a layer during capture and checks parallel refreshes. |
| [#357](https://github.com/androidbroadcast/Featured/issues/357) | The legacy local observation factory is outside the 2.0 graph. [InitializationTest](../../../core/src/commonTest/kotlin/dev/androidbroadcast/featured/InitializationTest.kt) and [InspectionRecoveryTest](../../../core/src/commonTest/kotlin/dev/androidbroadcast/featured/InspectionRecoveryTest.kt) cover a failed opening, a newer publication, recovery with unchanged values and session-local confirmation without publication. A successful fetch alone cannot heal a failed activation. |
| [#359](https://github.com/androidbroadcast/Featured/issues/359) | The 2.0 Firebase adapter filters SDK defaults. [OfflineFirebaseSdkTest](../../../providers/firebase/src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt) activates local templates and checks fallback provenance with the actual SDK. The [JVM adapter tests](../../../providers/firebase/src/test/kotlin/dev/androidbroadcast/featured/firebase/Alpha01FirebaseTest.kt) interrupt activation and capture. Other legacy adapters are outside the supported bundle. |
| [#361](https://github.com/androidbroadcast/Featured/issues/361) | [OverridesTest](../../../featured-overrides/src/commonTest/kotlin/dev/androidbroadcast/featured/overrides/OverridesTest.kt) resets shared storage in one publication. Independent accounts immediately resolve their own current underlying values, observed values follow, old snapshots stay unchanged and a failed clear retains the committed layer. |

## Cancellation and account changes

A provider cancelling its pending-update stream after a notification used to appear
to the subscriber as successful completion. Joining the collector waited for it to
finish but discarded its cancellation. The reader now awaits the result and treats
session closure as normal completion. Caller cancellation still propagates. A later
subscription starts a fresh collection.

- [SubscriptionTest](../../../core/src/commonTest/kotlin/dev/androidbroadcast/featured/SubscriptionTest.kt)
  exercises provider cancellation, resubscription, close and cancellation on either
  side of an activation. The fake clears its mutable map immediately after publishing.
  Readers keep the complete published version. A fixed decision takes precedence
  from the first read even when the remote value disagrees.
- [Compose first-frame test](../../../featured-compose/src/commonTest/kotlin/dev/androidbroadcast/featured/compose/CollectAsStateTest.kt)
  records committed frames while switching accounts, parameters and groups.
  Scalar reads use the current account immediately. Group state starts with its
  documented null or explicit seed. Updates from the old account stay there.
- [Offline startup](../../cookbook/offline.md) and [login changes](../../cookbook/sessions.md)
  test storage failures, reset behind a suspended commit and a response completing
  after the next login. A provider must reject obsolete results before storing them.
  Closing a reader leaves application-owned operations running.

## Run the checks

```sh
./gradlew :core:jvmTest :featured-compose:jvmTest :featured-overrides:jvmTest \
  :providers:firebase:testDebugUnitTest :sample:shared:jvmTest :sample:desktop:jvmTest
./gradlew :core:koverVerify :featured-compose:koverVerify :featured-overrides:koverVerify \
  :providers:firebase:koverVerify :core:checkAndroidApi
```

Run the common tests on the Apple Silicon simulator with the corresponding
`iosSimulatorArm64Test` tasks for core, Compose, overrides and sample shared.
The [offline SDK test](../../../providers/firebase/src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt)
also needs an Android device or emulator and AndroidJUnitRunner. The [CI emulator step](../../../.github/scripts/test-android-device.sh)
runs both suites on API 35 and checks for executed test cases in the XML reports.
On a dedicated test emulator, run the same Gradle tasks locally.

```sh
./gradlew :providers:firebase:connectedDebugAndroidTest :sample:android-app:connectedDebugAndroidTest
```
