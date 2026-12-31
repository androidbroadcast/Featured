# Require a supported build and a positive server decision

Use two internal flags and one [feature-owned function](../../integration/policies/consumer/rollout/src/main/kotlin/Rollout.kt).
Fix the build gate at the application output. Require a remote candidate for the other
gate. This keeps the first read off, even with a deliberately positive descriptor default.

```kotlin
// Feature module
flags("RolloutFlags") {
    "supported"(key = "rollout.build", default = false) { requireConfig() }
    "confirmed"(key = "rollout.confirmation", default = true) {
        remoteKey("rollout")
        resolver(Resolver.RemoteRequired)
    }
}

// Application
config {
    "rollout.build" {
        force(false)
        profile("beta") { force(true) }
    }
}
```

```kotlin
public fun ConfigReader.canUseRollout(): Boolean =
    isSupportedEnabled() && isConfirmedEnabled()
```

The feature exports one function per pair. Its two generated getters stay internal.
The [full declarations](../../integration/policies/consumer/rollout/build.gradle.kts) and
[profile bindings](../../integration/policies/consumer/app/build.gradle.kts) also include
a one-flag comparison. Independent unpaired flags work as before.

## Startup and refresh

While the provider initializes, keep the UI on the existing path. If it needs a
reader during that interval, a separate `Featured.create()` without a provider
has no confirmation. Close that temporary session after switching to the prepared
reader. Initialization and the first remote request are separate events.

Start with empty active values. Supply a provider that knows the origin of each value.
The [sample adapter](../../integration/policies/consumer/app/src/main/kotlin/Rollout.kt)
publishes a positive value only for an explicit server decision. An SDK can return
`true` for its own default. Publishing that string would make it indistinguishable
from server confirmation. If the origin is unknown, omit the key. Firebase's Featured
adapter filters SDK defaults. Use a provider with equivalent provenance guarantees.

```kotlin
val session = Featured.create { provider(remote) } // Awaits provider initialization.
val live = session.configValues
if (live.canUseRollout()) showPreview()
val result = session.refresh() // Explicit request, check Failure in the host.
if (live.canUseRollout()) showPreview()
```

| Build gate | No confirmation, pending, failure on first fetch or missing key | Explicit false | Explicit true |
|---|---|---|---|
| Off | Off | Off | Off |
| On | Off | Off | On |

The pair short-circuits when the gate is off. No remote lookup occurs in that
read. Other features can still share a provider and choose when to fetch.
Host authorization for a privileged action must also be enforced on the server.

This example requires a fresh confirmation after each restart. A failed refresh
keeps the active decision for the same login. A successful response is a full
replacement, so omission revokes the previous confirmation. For a patch protocol
merge unchanged keys and represent a deletion explicitly. See
[offline validity](offline.md) and [account changes](sessions.md). Reject delayed
responses for the previous login before storing or publishing them.

## Alternatives and QA

- A single `remote("rollout", Resolver.AllOf, buildDefault)` combines the effective
  default and the remote candidate. It reads the candidate even when the default
  is false. A QA override replaces the entire combined result. Use it when that
  behavior is desirable. A false default alone offers no removal guarantee.
- In the pair, a forced build gate wins over QA writes. A debug override can
  simulate the confirmation only on a supported build. Give production no
  override layer. A build-specific default is still mutable and cannot replace
  a release force for this purpose.
- The [legacy strategy tests](../../legacy-core/src/commonTest/kotlin/dev/androidbroadcast/featured/ValueResolutionStrategyTest.kt)
  register `ValueResolutionStrategy` with a selected key set. The strategy receives
  already read local and remote candidates **for one parameter**. Only `ANY` can
  provide both. A scoped-out provider gives no candidate. Before warm-up the
  cached API returns the descriptor default, including an unsafe positive one.
  Featured 2.0 uses generated readers and policies. Keep the two runtimes in
  separate dependency graphs.

## Verify the decision and the APK

```sh
./gradlew :legacy-core:jvmTest --tests '*ValueResolutionStrategyTest'
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
python3 -B scripts/verify-application-policies.py --repo "$repo" --negative --panel
python3 -B scripts/verify-application-policies.py --repo "$repo" --ir
```

[Release tests](../../integration/policies/consumer/app/src/testRelease/kotlin/RolloutTest.kt)
pause initialization and the first request separately. They inject failure, omit the key,
return a positive SDK default and deliver real true and false decisions. They also
count candidate lookups.
[Debug tests](../../integration/policies/consumer/app/src/testDebug/kotlin/PolicyTest.kt)
exercise shared overrides. The [R8 check](../../scripts/verify-application-policies.py)
inspects all DEX string loads in the APK and AAB in both IR modes.
`FT_ROLLOUT_9926` must disappear from alpha, where the gate is fixed off.
Beta and control must retain it **and** the `FT_PREVIOUS_1749` fallback.
A fixed-on build supports rollout but still requires server confirmation.
