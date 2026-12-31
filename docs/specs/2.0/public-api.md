# Featured 2.0 public API review

The [Android](../../../integration/policies/consumer/app/build.gradle.kts),
[iOS and Desktop](../../../integration/policies/consumer/launcher/build.gradle.kts)
consumers use one [producer](../../../integration/policies/producer/build.gradle.kts).
A release can fix a decision without changing the library another application uses.
Keep both plugin IDs, the BOM and the libraries on one version. Recompile all producers
when upgrading from an alpha. See the [toolchain matrix](../../toolchains.md).

## Supported entry points

| Consumer action | Contract for 2.0 |
|---|---|
| Declare a key | Apply `dev.androidbroadcast.featured` in the producer. Put declarations in a named `flags` group. Keys have one owner. Local names, remote keys and public Kotlin names serve different purposes. Multiple keys may share one remote key. |
| Choose visibility | `packageName` defaults to `dev.androidbroadcast.featured.generated`. Set it per producer. Groups inherit module visibility, initially `INTERNAL`. Use `FeaturedVisibility.PUBLIC` and an API dependency on core for a shared group, or [export one decision](../../cookbook/export-a-decision.md) through an ordinary Kotlin function. |
| Select an output | Apply `dev.androidbroadcast.featured.application` to the final app. Use `config` for complete modes and `profiles` for bindings. A selected profile replaces the base mode. Unconfigured catalog flags use their declaration default unless `requireConfig()` or `requireConfigByDefault()` requires a binding. Use `allowModes` for output restrictions. |
| Set local rules | Match the full Android variant name or a declared KMP `target`. Plain JVM supports base declarations. Keep inline producer rules and catalog modes for a key mutually exclusive. `defaultFor` remains overridable. `forceFor` or catalog `force` wins from the first read. |
| Read a decision | Call the generated `ConfigReader` extension, normally `is<Name>Enabled()` for a Boolean and `get<Name>()` otherwise. A custom `getter` is part of the producer's API. `FeatureFlag` is an opaque reference for QA and tests. The same getter works on live values, a full snapshot and the generated group snapshot. |
| Read a parameter | String, Int, Long and finite Double declarations expose typed `ConfigParam<T>` handles. The descriptor's `defaultValue` is the declared base. `reader.defaultValue(param)` reports the effective build default. `reader.inspect(param)` also gives the winning source and candidate status. |
| Observe state | Retain `session.configValues` for live reads. Use `observe(param)` for a non-Boolean parameter or `snapshots(group)` for a consistent group. The optional [Compose adapters](../../../featured-compose) follow the same distinction. A retained snapshot survives session close. |
| Test a consumer | Use `testConfigValues` for direct decisions, `TestRemoteConfig` for real resolution and `FeaturedRule` for JUnit 4 installation. `testProfile` selects isolated library test bindings. An exact task selection wins over the module selection. Keep the two testing artifacts on test classpaths. |

See the [DSL](dsl.md) and [Gradle plugin guide](../../../featured-gradle-plugin/README.md)
for full examples. Changing a published key, group, package, getter, default or selected
mode can break a consumer even if the core ABI stays identical.

## Runtime decisions

1. The application owns the provider and calls suspending `Featured.create { provider(remote) }`.
   Opening prepares overrides and calls `initialize()` on the provider. The session keeps
   `initializationError` for diagnosis. A failed initialization can recover through a new
   active version or a successful activation or refresh. Reads use memory only.
2. Implement `RemoteConfig.active` and `refresh()`. Publish a fresh immutable version with
   `activeValues(map)` or implement `StableValues` for genuinely immutable memory. A missing key
   returns null. A positive SDK default must be distinguishable from a server response before
   using it for a confirmed rollout. The [Firebase adapter](../../../providers/firebase/README.md)
   imports only remote entries.
3. `fetch()`, `activate()` and `updates` are optional. Unsupported operations throw
   `UnsupportedOperationException`. A `PendingUpdate` is a notification, with null keys
   meaning the whole source. Activation is explicit. Check `Success`, `NoChanges` or
   `Failure` on `UpdateResult`. Coroutine cancellation propagates. Closing a session ends
   its observations and leaves the provider under application ownership.
4. Force takes priority over an override, which takes priority over the automatic resolver.
   `Standard` prefers a decoded remote value and otherwise uses the effective default.
   `DefaultOnly` skips the provider. For Booleans `RemoteRequired` needs a positive candidate,
   `AllOf` also needs a positive effective default and `AnyOf` accepts either. Invalid,
   absent, disconnected and failed candidates count as false for these three Boolean modes.
   See the [runtime audit](runtime-audit.md), [offline](../../cookbook/offline.md)
   and [session](../../cookbook/sessions.md) tests.
5. Keep [QA writers](../../../featured-overrides/README.md) in selected builds. Attach one
   `FeaturedOverrides` coordinator per store to all sessions using it. `override` and
   `resetOverride` reject fixed values. Reset reveals each account's latest underlying
   value. `OverrideEditor` can expose the effective value, automatic source, masked candidate
   and write access. Request the optional [Inspector](../../../featured-inspector/README.md)
   only in QA. The release classpath checks exclude writers, UI and test helpers.

## Diagnostics and stability

| Failure | Correction |
|---|---|
| `Duplicate Featured key` | Read both owners in the diagnostic. Remove the second declaration. Multiple paths to the same producer are valid. |
| `Missing required config` or a missing policy binding | Put the catalog on the selected runtime graph and apply the application marker to the final output. For isolated tests include the catalog as a test dependency. |
| `Unknown target or variant` | Use an exact name from the declaring project. |
| `Featured IR disabled` | Generated readers still work. Use the exact supported compiler for IR. Check the [final binary](removal.md) for branch removal. |
| `Featured infrastructure only` | Use the generated getter, typed handles and the QA or testing APIs. |

`@FeaturedInternalApi` requires explicit opt-in at error level. Generator constructors,
descriptor extraction, schema annotations, internal policy and layer bridges serve generated
code and first-party integrations. They carry no application compatibility promise.
Gradle task implementation classes and compiler internals are implementation details.
The documented DSL, plugin IDs, task invocations and generated Kotlin accessors form
the consumer contract. The optional IR plugin is coupled to the exact compiler.
Legacy providers, the old platform and the old debug UI remain outside the
[2.0 publication set](../../../CONTRIBUTING.md#check-the-20-publication-bundle).

Android follows the [major-version compatibility policy](../../../CONTRIBUTING.md#versioning-policy).
iOS, Swift interop and JVM/Desktop are preview and can change in a minor release.
Shared changes that affect Android still need Android review.

## Reproduce the API checkpoint

The pre-release [ABI snapshots](../../../api/published) capture seven JVM artifacts,
including the Gradle DSL and JUnit 4, and five Kotlin/Native library dumps combining
`iosArm64` and `iosSimulatorArm64`. They include implementation bridges visible in the
binary so that changes receive review. The [Android gate](../api-compat-gate.md)
continues to check the Android libraries, including Firebase, independently.

```sh
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
./gradlew checkAndroidApi :android-api-compat:test
./gradlew -p gradle/android-api-compat checkPublishedApi -PfeaturedApiRepo="$repo"
python3 -B scripts/check-consumer.py --repo "$repo" --compatibility
```

On Apple Silicon add `--ios` and the Xcode argument in the toolchain matrix.
Use `dumpPublishedApi` for a proposed change, then run
`git diff --no-index api/published gradle/android-api-compat/build/published-api`.
Review each change against a consumer and update only the approved snapshots.
Neither task writes the tracked files. Repeat at a beta or RC checkpoint and on later
changes. A signature comparison cannot prove source compatibility, generated names,
selected defaults, coroutine behavior, Swift imports or optimizer behavior.
CI covers those separately with positive and negative consumer builds, runtime tests,
the Swift package check and optimized binary probes.
