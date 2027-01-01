# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Build one getter with local, remote and fixed profiles directly from the [getting started guide](docs/getting-started.md). Link the published consumer, R8 and toolchain evidence. [#414](https://github.com/androidbroadcast/Featured/issues/414)
- Verify [independent Android, JVM and iOS consumers](docs/releases/2.0.0-rc01/consumers.md) against Maven Central and check downloaded files against the signed release inventory. [#409](https://github.com/androidbroadcast/Featured/issues/409)
- Inspect real Android calls and paired DEX markers with Kotlin IR enabled and disabled in [standalone builds from Maven Central](docs/releases/2.0.0-rc01/r8.md). [#408](https://github.com/androidbroadcast/Featured/issues/408)

### Fixed

- Allow the Lint job on `develop` to restore missing Gradle dependencies for later PRs. Retry only rate-limited Maven Central classpath downloads before Spotless starts. [#442](https://github.com/androidbroadcast/Featured/issues/442)
- Cache and verify Robolectric’s native runtime separately so Android lint and unit tests can reuse the same POM and JAR when Central rate limits downloads. [#437](https://github.com/androidbroadcast/Featured/issues/437)
- Allow the local publication check to inspect all 32 Central tasks for a development snapshot without release credentials. Keep placeholders confined to the Gradle dry run. [#435](https://github.com/androidbroadcast/Featured/issues/435)

## [2.0.0-rc01](docs/releases/2.0.0-rc01/notes.md)

Release candidate for Android, iOS and JVM/Desktop. Keep both plugins, the BOM and
consumer libraries at `2.0.0-rc01`. Rebuild all modules when upgrading.

### Added

- Verify signed Central artifacts, protect prerelease status and check the prepared Swift package in a fresh consumer. Follow the [release and recovery runbook](docs/releases/2.0.0-rc01/runbook.md). [#412](https://github.com/androidbroadcast/Featured/issues/412)
- Measure build time, classpath scans, memory and R8 output on a 50-module graph. Compare the [release candidate](benchmarks/results/2026-12-30/rc01.md) with a handwritten app and the published alpha04 baseline. [#378](https://github.com/androidbroadcast/Featured/issues/378)
- Define the [supported 2.0 entry points and diagnostics](docs/specs/2.0/public-api.md) and check 12 staged JVM, plugin and Kotlin/Native ABI snapshots alongside the Android gate. [#406](https://github.com/androidbroadcast/Featured/issues/406)
- Exercise a [fail-closed rollout](docs/cookbook/confirmed-rollout.md) with a fixed build gate, an explicit server decision, a positive SDK fallback and a comparison with legacy strategies. [#366](https://github.com/androidbroadcast/Featured/issues/366)
- Show how to [expose one decision across modules](docs/cookbook/export-a-decision.md) while keeping the generated group and sibling accessors internal. [#364](https://github.com/androidbroadcast/Featured/issues/364)
- Test [account changes and stale remote work](docs/cookbook/sessions.md), including logout during an in-flight write and restart after a failed clear. [#365](https://github.com/androidbroadcast/Featured/issues/365)
- Test [offline startup and persistent server confirmation](docs/cookbook/offline.md) with both fresh-only and reusable launch policies. [#367](https://github.com/androidbroadcast/Featured/issues/367)
- Document and test the [minimum and recommended toolchains](docs/toolchains.md), including Xcode, the Inspector SDK requirement and the exact diagnostic for IR fallback. [#413](https://github.com/androidbroadcast/Featured/issues/413)

### Fixed

- Cache only the verified Android 34 and 35 [Robolectric SDKs](CONTRIBUTING.md#robolectric-sdks) for both Linux CI jobs. [#431](https://github.com/androidbroadcast/Featured/issues/431)
- Share the SDK stage for the [offline Robolectric tests](CONTRIBUTING.md#robolectric-sdks) in AppMetrica, SharedPreferences and the Android sample. [#427](https://github.com/androidbroadcast/Featured/issues/427)
- Keep the hosted API 35 test display awake, run device suites sequentially and verify the checkout activity has focus before reading the clipboard. [#425](https://github.com/androidbroadcast/Featured/issues/425)
- Wait for the Android clipboard after the report preview closes and verify the first readable clip has exactly one item matching the review. [#423](https://github.com/androidbroadcast/Featured/issues/423)
- Stage the Android sample’s instrumented SDKs through Gradle so the Robolectric test processes work offline. [#421](https://github.com/androidbroadcast/Featured/issues/421)
- Propagate provider cancellation to pending-update subscribers. Keep normal completion on session close. See the [runtime review and regression tests](docs/specs/2.0/runtime-audit.md). [#411](https://github.com/androidbroadcast/Featured/issues/411)
- Restrict the Central workflow to the [32 supported 2.0 publications](CONTRIBUTING.md#check-the-20-publication-bundle). Check the task graph, staged artifacts, plugin markers and transitive dependencies before upload. [#410](https://github.com/androidbroadcast/Featured/issues/410)

## [2.0.0-alpha04](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha04/featured-bom-2.0.0-alpha04.pom) - 2026-12-30

All 32 publications are available on Maven Central, including both Gradle plugin markers. The [upload job](https://github.com/androidbroadcast/Featured/actions/runs/52658148870) timed out waiting for Central. We [verified the published artifacts](docs/specs/2.0-alpha04/verification.md#после-публикации) with a [standalone Android project](integration/version-catalog/README.md).

### Added

- Require catalog entries by default per producer and validate effective modes per application profile, including transitive flags and exact-key exceptions. Compare two existing builds with `compareFeaturedPolicies`. [#400](https://github.com/androidbroadcast/Featured/issues/400) · [#401](https://github.com/androidbroadcast/Featured/issues/401) · [#388](https://github.com/androidbroadcast/Featured/issues/388)
- Use [one Featured version](integration/version-catalog/README.md) for plugin aliases, the BOM and a convention plugin in an included build. [#402](https://github.com/androidbroadcast/Featured/issues/402)
- Build a custom QA screen with the Compose-free `OverrideEditor`. Opt in to generated group discovery with `overrideEditor()`. Review typed updates, reset groups and undo the last edit across shared sessions. [#385](https://github.com/androidbroadcast/Featured/issues/385) · [#403](https://github.com/androidbroadcast/Featured/issues/403)
- Explain the selected build policy and masked remote candidate. Edit Boolean overrides with Auto, On and Off, filter by candidate problems or build defaults, pin favorites and follow a shared remote key. [#379](https://github.com/androidbroadcast/Featured/issues/379) · [#380](https://github.com/androidbroadcast/Featured/issues/380) · [#382](https://github.com/androidbroadcast/Featured/issues/382) · [#387](https://github.com/androidbroadcast/Featured/issues/387)
- Opt in to host-authorized provider commands and bounded session history, compare two captures, copy redacted reports and review named JSON overrides. [#381](https://github.com/androidbroadcast/Featured/issues/381) · [#383](https://github.com/androidbroadcast/Featured/issues/383) · [#384](https://github.com/androidbroadcast/Featured/issues/384) · [#386](https://github.com/androidbroadcast/Featured/issues/386)
- Reproduce offline provider failures in Checkout lab and measure explicit getter call sites in the QA benchmark. [#389](https://github.com/androidbroadcast/Featured/issues/389) · [#390](https://github.com/androidbroadcast/Featured/issues/390)
- Select a catalog profile for isolated library tests with `featured { testProfile("development") }`. An optional `task` selects a single test output. The default remains the base mode. [#399](https://github.com/androidbroadcast/Featured/issues/399)
- Apply `FeaturedBindingCheckPlugin` in shared build logic to catch missing policy bindings before running JVM tests or packaging Android applications. See [module setup](featured-gradle-plugin/README.md#checking-shared-build-logic). [#398](https://github.com/androidbroadcast/Featured/issues/398)

### Fixed

- Resolve iOS QA dependencies together with the application. This prevents duplicate Kotlin/Native libraries when the host and Inspector depend on different versions of the same module.
- Android library tests now index a published AAR's classes once, even when AGP also exposes them as Java resources. This avoids a false `Duplicate Featured key` error for transitive flags.

## [2.0.0-alpha03](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha03/) - 2026-12-28

[Published to Maven Central](https://github.com/androidbroadcast/Featured/actions/runs/52330593380) with both Gradle plugin markers and Inspector. See the [release guide](docs/specs/2.0-alpha03/README.md).

### Changed

- Replace category policies and compiled Rules.kt exceptions with a distributed Gradle catalog. Every configured Boolean has one base mode and optional complete modes per profile. Rebuild all producers and consumers. See [migration](docs/specs/2.0-alpha03/integration.md#миграция-с-alpha02).
- Bind local, remote and forced modes to Android variants, JVM outputs and iOS frameworks. Check duplicate owners, stale keys, unknown profiles and missing required configuration before packaging.
- Show a searchable declaration description in Inspector and record selected modes and owners in the build report.

### Added

- An [Android R8 recipe](docs/specs/2.0/removal.md#проверяемый-рецепт-android-r8) and CI check
  for guarded code in final APKs and AABs, with IR on and off and with a positive control.

## Earlier development work before the alpha redesign

### Added

- A session owner can perform one remote fetch and call `ConfigValues.refresh()` on peer containers to update their observers and warmed getters. (#338)

- Android-only `featured-appmetrica-provider` reads remote flags through Varioqub. Maven Central
  publication waits for the release process. (#204)
- Sample verification path for a disabled local flag, not a library behavior change.
  [docs/flag-stripping-runbook.md](docs/flag-stripping-runbook.md) names the Gradle and Xcode
  commands that show `new_checkout` stripped from the Android, Desktop, and iOS sample apps.
  The sample gains a class reached only through that flag, and two unfolded control tasks that
  keep the class when the accessor is not folded. (#213)
- Android public signatures are dump-and-checked by `checkAndroidApi`. A difference in a gated
  module's committed Android dump fails CI until that baseline is updated in the same change.
  The module list is in `docs/specs/api-compat-gate.md`. Preview iOS and JVM are not in the gate,
  and the gate does not compute the version bump. (#225)
- Gradle plugin: `dev.androidbroadcast.featured` and `dev.androidbroadcast.featured.application`
  add generated Kotlin to compilation automatically (KMP `commonMain`, Kotlin/JVM `main`, or, for
  the aggregator registry, the AGP `main` source set). Android application and library flag
  compilations use `build/generated/featured/buildType/<buildType>` instead of AGP `main`.
  Manual `srcDir` / `dependsOn` wiring is no longer required.
  `generateFeaturedRegistry` writes to `build/generated/featured/registry`, separate from
  `generateConfigParam`'s `build/generated/featured/commonMain`. (#249)
- Gradle plugin: `discard(classSpec)` on a local boolean flag whose release effective default
  is `false` emits an R8 `-checkdiscard` rule for that class specification. The rule runs in the
  same R8 pass as the generated `-assumevalues` rules (application variants directly, library
  modules through consumer rules). A release build fails if those classes are kept. Flags that
  do not call `discard(...)` are unchanged; the generated file is empty and is a no-op.
  `discard(...)` on a remote flag fails the build.
- Gradle plugin: a local flag keeps its `default` as the base default. `defaultFor(buildType, value)`
  sets a different default for that Android build type. A build type with no `defaultFor` uses the
  base default. R8 `-assumevalues` and `-checkdiscard` use the release build type's effective
  default. A debug build-type default is not the release rule. Product flavors are not supported.
  iOS `DISABLE_` conditions, generated iOS constants, and non-Android compilations use the base
  default. `defaultFor` does not write a stored override. A stored local value still wins.
  `default = true` plus `defaultFor("release", false)` keeps iOS on `true` while Android release
  R8 assumes `false`.

### Changed

- **Breaking in 2.0:** local persistence uses scoped keys. Existing bare-key overrides stay in storage; applications choose which values to migrate before startup. See the [1.2.0 upgrade guide](docs/upgrade-from-1.2.md). (#324)

- Documentation clarification, no API change: `ValueResolutionStrategy` guidance now shows how to
  enable a selected boolean flag only when both the local value and the remote value are
  explicitly `true` (`localValue?.value == true && remoteValue?.value == true`). The combined
  result's source is `ConfigValue.Source.UNKNOWN`, chosen by the strategy; the library does not
  stamp a combined source. Two generated flags with the same name are not this mechanism. (#296)
- The same name in `localFlags` and `remoteFlags` is no longer one store. Generated local flags
  are `FlagScope.LOCAL` and generated remote flags are `FlagScope.REMOTE`. Local storage and the
  snapshot are keyed by scope plus key (`LOCAL:FEATURE_X`, `REMOTE:FEATURE_X`, `ANY:FEATURE_X`),
  so a previously stored bare key is not that slot. A hand-written `ConfigParam` that omits
  `scope`, and already compiled callers of the old constructor, stay `FlagScope.ANY` and still
  resolve `local ?: remote ?: default`. Remote providers still look up the public key. (#294)
- Documentation: the [Sample App](https://github.com/androidbroadcast/Featured/wiki/Sample-App)
  wiki page matches the current multi-module sample. Feature modules declare flags,
  `:sample:shared` aggregates them, and UI observes flags through public bridges. (#214)
- Dependency updates: Firebase BOM 34.19.0 (latest 34.x; 35.x is a separate major), SKIE 0.10.15,
  Spotless 8.10.4, and Kover 0.9.11.
- Dependency updates: Kotlin 2.4.20, Compose Multiplatform 1.12.2, Compose Hot Reload 1.2.0,
  kotlinx-serialization 1.12.0, AndroidX AppCompat 1.8.0, Core 1.19.1, DataStore 1.3.0,
  Lifecycle 2.11.0, vanniktech maven-publish 0.37.0, and Gradle plugin-publish 2.2.1.
  Kotlin stays on 2.4.20 because SKIE 0.10.15 does not support 2.4.21. AGP stays 9.2.1
  because 9.4.1 requires Gradle 9.6.0.

### Fixed

- The iOS sample tests its Combine publisher in XCTest and uses the checkout producer’s generated Swift conditions for Release builds. (#341, #342)
- SwiftPM release preparation now records the binary checksum before tagging. The release job verifies the uploaded archive and resolves the exact package version. (#325)
- Cached reads converge to the provider result when a flag disappears. Warm-up publishes one complete batch and preserves concurrent slot writes. Incompatible handwritten descriptors report the scoped key and conflicting types. (#322, #327, #330)
- The debug inspector distinguishes same-key rows by scope, labels base defaults, and makes remote flags read-only. Test fixtures can now seed remote values by public key, including fallback reads from an ANY descriptor.
- Gradle generation preserves string defaults and metadata across producer and registry source generation. Remote accessors that collide with a local getter in the same package gain a `_remote` suffix. The registry reports incompatible types for a shared scoped key with both module names. (#328, #329, #330)
- Android consumers can minify fractional Float and Double defaults. R8 return assumptions are limited to supported types and simple string literals. (#323)


- On iOS, the default provider-error logger safely logs the stack trace and lets reads fall back when a provider throws. (#321)

- Published `featured-firebase-provider` now requires Guava `33.8.0-android`, and published
  `featured-appmetrica-provider` now requires OkHttp `4.12.0`, so those consumer runtime edges
  no longer resolve the vulnerable Guava and OkHttp/Okio coordinates. (#224)
- Release stripping is now checked as one loop: the compiled generated accessor must match
  the `-assumevalues` rule, `assembleRelease` must drop a class declared with `discard(...)`,
  and that release build fails if the class is kept. A hand-written R8 copy of the accessor
  no longer counts as that guarantee.
- Gradle plugin markers are published to Maven Central again, so
  `plugins { id("dev.androidbroadcast.featured") version "…" }` and
  `id("dev.androidbroadcast.featured.application")` resolve. The Plugin Portal redirects
  marker lookups to Maven Central and does not serve an unapproved plugin; markers were
  absent from Central for every stable release after 1.0.0-Beta1. (#247)

### Removed

- Kotlin/Native `iosX64` (Intel iOS Simulator) from every library module, the sample, CI framework
  linking, and the published `FeaturedCore` XCFramework. `iosArm64` (device) and
  `iosSimulatorArm64` (Apple Silicon simulator) stay. The next XCFramework release has no
  Intel-simulator slice. The sample Xcode project excludes simulator `x86_64`, because a generic
  simulator build otherwise asks Compose to sync resources for the removed target.

## 2.0.0-alpha02 · 2026-12-28

[Published to Maven Central](https://github.com/androidbroadcast/Featured/actions/runs/52246171137) with both Gradle plugin markers and Inspector. See the [Android integration and migration guide](docs/specs/2.0-alpha02/integration.md).

### Changed

- [Featured Inspector](featured-inspector/README.md) now groups compact rows by feature.
  Search includes Kotlin names, types and categories. Select a flag for live diagnostics,
  typed editing and reset. **Reset all** clears local overrides across connected features
  in one file write and restores each account's normal resolution on Android, iOS and Desktop.
  The mobile inspector draws edge-to-edge and keeps controls clear of the system bars and keyboard.
- [Checkout lab](sample/README.md) shares application profiles across Android, iOS and
  Desktop. Debug collects eight settings in one editable inspector. Release removes
  three experimental branches and keeps the promotions rollout dynamic.
- **Breaking generated API.** Read Boolean flags with the generated `ConfigReader` getter
  on live values, full snapshots and group snapshots. A flag reference now has type
  `FeatureFlag` and supports QA writes and test inputs. Subscribe to the group for updates.
  Regenerate all producer modules and rebuild consumers with matching plugin and runtime
  versions. Custom `TestValuesBuilder` implementations need a `set(FeatureFlag, Boolean)`
  overload. Numeric and string parameters keep their existing read APIs.
- A module-local `forceFor` returns a literal even with the optional IR plugin disabled.
  Application profiles supply the constant during final assembly and linking.
  See the [branch removal contract](docs/specs/2.0/removal.md).

### Added

- [Application profiles](docs/specs/2.0/dsl.md) select `dynamic()` or `force(Boolean)`
  for categorized flags in prebuilt AAR, JAR and KLIB dependencies. Bind profiles to
  Android variants, iOS frameworks and Desktop launchers. Typed per-flag exceptions,
  per-output reports and a [cross-platform verification build](scripts/verify-application-policies.py)
  cover the same binaries across applications.
- [Featured Inspector](featured-inspector/README.md) restores the debug flag screen for the
  2.x session API on Android, iOS and Desktop. It shows live resolution diagnostics and
  edits or resets local overrides. Android applications can opt in with
  `inspector { enableFor("debug") }` to collect all groups from the selected dependency graph.
- An opt-in [Android Remote Config check](docs/specs/2.0-alpha02/firebase-live.md) for
  explicit activation, shared listeners, snapshots and offline restart. A separate
  rehearsal runs without a Firebase project. (#375)
- Standalone [JVM and Android benchmarks](benchmarks/README.md) for the published alpha01
  runtime and a [50-module Android build](benchmarks/builds.md) with cache, IR, DEX and R8 checks. (#377, #378)
- A [binary regression check](scripts/check-alpha01-regressions.py) that runs the same five
  tests against the published alpha01 Android libraries and an isolated local build. (#372–374)

### Fixed

- A failed initialization can no longer hide a concurrent publication. Inspector diagnostics
  also recover after a successful refresh or activation that keeps the current version.
  The sample updates live sources on equal-value overrides and resets while preserving snapshots.
- Android and JVM packaging now reject calls to a policy whose declaration was stripped
  from a dependency, including method-body changes that leave public signatures intact.
- Compose Desktop launchers use the local profile. Debug-only flag dependencies now supply
  both the inspector catalog and the corresponding decisions.
- Generated inspectors in application profiles require `overrides()` and an attached
  store for editing. On Android without profiles, `inspector { enableFor(...) }` adds
  the override dependency and allows editing when a store is attached. Native QA code
  can no longer access internal members of libraries through the inspector's friend paths.
- Gradle registers separate editor sources for each [typed rules file](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/docs/specs/2.0/dsl.md#работа-с-правилами-в-ide).
  Editor preparation does not execute application rules or package them with the application.
- Android apps and libraries can keep rules for variants disabled through `beforeVariants`.
  Featured still rejects unknown names and conflicting rules.
- After a shared provider publishes a fresh active version, every session reports missing keys
  consistently. The opening error and previously captured snapshots keep their original diagnostics. (#373)
- Firebase keeps activation and map publication ordered when the caller cancels. Later reloads
  and activations wait for the SDK task while fetches remain independent. (#372)
- Firebase merges pending keys for slow listeners and signals a full invalidation when a
  batch exceeds 256 distinct keys. Activation remains explicit. (#374)

## [2.0.0-alpha01](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha01/featured-bom-2.0.0-alpha01.pom) - 2026-12-22

### Maven Central

- Introduced grouped Gradle declarations for Boolean, Int, Long, Double and String, exact module variants and KMP targets. Application keys now have one owner across the selected binary graph.
- Added asynchronous Featured sessions, synchronous readers, five built-in Boolean policies, diagnostics, explicit remote commands, coherent snapshots and Compose Runtime adapters.
- Added the Android Firebase adapter, isolated QA persistence, portable testing helpers and a JUnit 4 installation rule.
- Added opt-in configuration of automatic Kotlin IR folding for fixed getters. Ordinary defaults remain dynamic. Removed generated default-based R8 and Swift conditions.
- Added independent Maven Local consumers, a two-account demo and [integration instructions](docs/specs/2.0-alpha01/07-integration.md). The new contract is incompatible with the earlier runtime. Legacy modules remain isolated.

## [1.2.0] - 2026-06-13

### Added

- `ConfigValues.warmUp(params)` — new suspend function that resolves the given params in parallel
  through the full priority chain and batch-writes the sync snapshot atomically, so
  `getValueCached` returns fresh values at startup without requiring active subscribers. Call
  `configValues.warmUp(GeneratedFeaturedRegistry.all)` once at app startup. `fetch()` and
  `initialize()` now automatically refresh all warmed params after their provider completes,
  keeping the snapshot current on every remote refresh cycle. (#261)
- `FeatureFlagsDebugScreen` now includes a search field and filters. A collapsible search bar
  filters flags by key and category; an «Overridden only» chip narrows the list to flags with
  active local overrides. Empty-result states provide contextual messages with a «Clear filters»
  action. State (query, search expanded, filter) survives configuration changes. (#263)
- Gradle plugin: `VerifyExpiredFlagsTask` — on every build that runs flag code generation, the
  plugin now emits a build warning for each feature flag whose `expiresAt` date is in the past.
  The check always runs even when upstream tasks are restored from cache, and is wired into all
  codegen paths so it cannot be bypassed by invoking a single generation task. (#265)
- Gradle plugin: new `expiredFlagsMode` DSL property (`featured { expiredFlagsMode = ExpiredFlagsMode.ERROR }`).
  Default is `WARN` (behavior unchanged); `ERROR` fails the build with a `GradleException` listing
  every expired flag (module, key, expiry date) instead of emitting warnings. Invalid `expiresAt`
  format values are never escalated regardless of the mode. (#266)
- `FeatureFlagsDebugScreen` gains a «Reset all overrides» action in the top bar. A confirmation
  dialog shows the number of overrides to be cleared; after reset, a snackbar with an **Undo**
  action restores the previous values. Partial failures (reset or undo) are reported
  individually. (#269)
- `ValueResolutionStrategy` — a pluggable policy that selects the final value from the resolved
  local, remote, and default candidates. Pass it via the new optional `resolutionStrategy`
  parameter of `ConfigValues`; the built-in `ValueResolutionStrategy.Default` preserves the
  classic `local ?: remote ?: default` chain, so existing consumers are unaffected. Enables
  policies such as "kill-switch AND" (local and remote must both be `true`) and remote-only
  resolution. (#276)
- Gradle plugin: new `generation { }` DSL block for customizing the generated code — package
  (`packageName`), object names (`className`, replaces the default `Generated{Local,Remote}Flags<Suffix>`
  name entirely), and visibility (`visibility = FeaturedVisibility.PUBLIC/INTERNAL`, default INTERNAL,
  applied to the objects and their `ConfigValues` extensions). Settings can be declared module-wide in
  `featured { generation { } }` and overridden per section in `localFlags { }` / `remoteFlags { }`.
  ProGuard `-assumevalues` rules and iOS const-val files follow the local section's effective package,
  keeping release-build DCE intact with custom packages. (#278)
- `NSUserDefaultsConfigValueProvider` now supports `TypeConverter` — call
  `registerConverter(KClass, TypeConverter)` or the inline reified overload (API mirrors
  `DataStoreConfigValueProvider` 1:1). Non-primitive values are serialized to String; enum flags
  declared in the shared DSL now work on iOS, restoring cross-platform parity. (#271)
- `FeatureFlagsDebugScreen` gains an optional `onError: (Throwable) -> Unit` parameter that
  receives all internal diagnostic errors (provider failures, override write errors, reset/undo
  failures). The default behavior (print to stdout with full stack trace) is preserved; pass `{}`
  to silence. Mirrors the `ConfigValues.onProviderError` contract. (#273)
- `FirebaseConfigValueProvider` now implements `InitializableConfigValueProvider`: `initialize()`
  calls `FirebaseRemoteConfig.ensureInitialized()` to warm the on-disk cache (activated, fetched,
  and defaults) into memory without a network fetch. As a result `ConfigValues.initialize()` makes
  previously persisted Remote Config values readable via `get()` immediately at app start, before
  the first `fetch()`. It does not activate fetched-but-unactivated config. (#163)

### Changed

- `ConfigValues` default `onProviderError` handler changed from a silent no-op to platform
  logging: Android uses `Log.w("Featured", …)`, iOS uses `NSLog`, JVM writes to `System.err`.
  Pass `onProviderError = {}` to silence. Exceptions thrown by a custom handler are swallowed;
  `CancellationException` is rethrown instead of being reported as a provider error. (#260)
- `LocalConfigValueProvider.observe()` contract is now normative: the flow always emits
  immediately on collection (the stored value, or `ConfigValue(defaultValue, Source.DEFAULT)`
  when the key was never written), then on every change. `SharedPreferencesConfigValueProvider`,
  `JavaPrefsConfigValueProvider`, `NSUserDefaultsConfigValueProvider`, and
  `InMemoryConfigValueProvider` are updated to this contract. `ConfigValues.observe()` now uses
  a trigger model — local emissions are change signals that drive a full `getValue()` re-resolve
  through the priority chain, eliminating the DEFAULT-clobbers-REMOTE flicker. (#267)
- `NSUserDefaultsConfigValueProvider.clear()` now limits deletion to keys written by this
  provider instance (tracked in a persistent index); previously `clear()` wiped the entire
  UserDefaults suite, which was destructive for `standardUserDefaults`. Foreign keys in the same
  suite are preserved. `clear()` now also notifies active `observe()` flows, emitting the
  DEFAULT-sourced value for every previously stored key. (#270)
- `ConfigValues` now reads **both** providers before resolving a value; previously the remote
  provider was skipped when the local provider returned a value. Resolved values are unchanged
  under the default strategy, but `onProviderError` may now be invoked for remote failures that
  were previously masked by a local override. (#276)
- Gradle plugin: the generated `ConfigValues` extensions are now split into two files —
  `GeneratedLocalFlagExtensions<Suffix>.kt` and `GeneratedRemoteFlagExtensions<Suffix>.kt`
  (previously a single `GeneratedFlagExtensions<Suffix>.kt`) — because each section can now have its
  own package and visibility. The ProGuard `-assumevalues` class name changed accordingly; both the
  sources and the rules are regenerated together by the plugin, so no consumer action is required.
  (#278)
- Dependency updates raised `androidx.core` to 1.19.0, which requires Android consumers to build
  with `compileSdk 37` or higher; the library itself now compiles with `compileSdk 37`. (#282)
- The firebase provider's `FetchException` is renamed to `FirebaseConfigException`. Since the type
  now wraps failures from both `fetch()` and `initialize()` — not only fetches — the
  operation-neutral name reflects its actual scope. **Breaking:** update any `catch`/references to
  use the new name. (#289)

### Removed

- Gradle plugin: the `scanAllLocalFlags` root-project aggregation task has been removed. The
  plugin no longer accesses `rootProject` and is now compatible with Gradle Project Isolation.
  Use `./gradlew resolveFeatureFlags` (Gradle name-matched task invocation) to resolve flags
  across all modules that apply the plugin. (#186)

### Fixed

- Gradle plugin: `toCamelCase` conversion now fully lowercases each word before capitalising
  the first letter, so ALL_CAPS flag keys produce correct camelCase names.
  `DARK_MODE` → `darkMode` (was `darkMODE`), `NEW_CHECKOUT_FLOW` → `newCheckoutFlow`
  (was `newCHECKOUTFLOW`). **Generated function/property names change for any multi-word
  ALL_CAPS flag key** (e.g. `isDarkMODEEnabled` → `isDarkModeEnabled`). (#248)

## [1.1.1] - 2026-06-04

### Fixed

- Generated ProGuard `-assumevalues` rules are now registered as `consumerProguardFiles` for
  `com.android.library` modules, ensuring rules are bundled into the AAR and applied by the
  consuming app's R8. Previously the rules were wired only via `variant.proguardFiles`, which
  has no effect in library modules and silently defeated dead-code elimination for flags
  declared in library modules. (#240)
- Flag descriptors are now wired to `ResolveFlagsTask` via a lazy `provider { }` instead of
  an eager `afterEvaluate` block. Changing a flag's `default` value in `build.gradle.kts` now
  correctly invalidates the build cache; previously the task could be served FROM-CACHE with
  the old default, causing stale generated output. (#241)

### Changed

- Maven Central releases are now promoted automatically when triggered by a version tag; the
  manual staging-promotion step in Sonatype Central Portal is no longer required. (#237)

## [1.1.0] - 2026-06-03

### Changed

- Lowered the minimum supported JDK / JVM bytecode target from 21 to 17. Featured artifacts now target JVM 17, widening consumer compatibility — projects on JDK 17 toolchains can now consume the library. Consumers on newer JDKs are unaffected. (#233)
- The Gradle plugin and its plugin marker artifact are now published to the Gradle Plugin Portal via a dedicated workflow; the Maven Central listing is kept free of plugin-marker artifacts. (#228, #231)

## [1.0.0] - 2026-05-30

### Removed

- `featured-registry` module — the runtime `FlagRegistry` global singleton and its `FlagRegistryDelegate` expect/actual are removed. Use `GeneratedFeaturedRegistry.all` (produced by the `dev.androidbroadcast.featured.application` plugin) or build an explicit `List<ConfigParam<*>>` instead.
- `featured-gradle-plugin` — `generateFlagRegistrar` task, `FlagRegistrarGenerator`, and `GenerateFlagRegistrarTask` are removed. Per-module `GeneratedFlagRegistrar.kt` files are no longer generated.
- Sample API — `registerSampleFlags()` is removed (was specific to the sample app's legacy wiring). The sample now uses `GeneratedFeaturedRegistry.all` (produced by the aggregator plugin) instead.

### Changed

- `FeatureFlagsDebugScreen` signature is now `(configValues: ConfigValues, registry: List<ConfigParam<*>>, modifier: Modifier = Modifier)` — accepts an explicit registry list instead of reading the (removed) `FlagRegistry` singleton. Pass `GeneratedFeaturedRegistry.all` for the recommended aggregator-plugin flow, or build the list inline for small projects.
- `:sample:shared` is now a pure aggregator: it applies `dev.androidbroadcast.featured.application`, declares `featuredAggregation(project(":sample:feature-*"))`, and consumes `GeneratedFeaturedRegistry.all`. The hand-written `SampleFeatureFlags.kt` is removed.
- Generator file names include a module-derived suffix (`GeneratedLocalFlagsSampleFeatureCheckout.kt`, etc.) — eliminates JVM class-name collisions when multiple modules share the same classpath. `@file:JvmName` is no longer emitted.
- `ExtensionFunctionGenerator` emits non-suspend `is*Enabled()` / `get*()` extension functions — they delegate to `getValueCached` and can be called from any context without a coroutine. Callers that previously wrapped them in `runBlocking { … }` or a coroutine scope can drop the wrapper.
- `ConfigValues.resetOverride` re-resolves the effective value synchronously through the full provider priority chain; [getValueCached] reflects the updated value immediately after the call returns.
- Generated `GeneratedLocalFlagsX` / `GeneratedRemoteFlagsX` objects are now `internal` to their declaring Gradle module — each feature module's flag declarations are an implementation detail and no longer leak across module boundaries. Cross-module flag introspection (e.g. the debug screen) flows exclusively through `GeneratedFeaturedRegistry.all`, which the aggregator plugin builds from per-module manifests. The sample app demonstrates the per-module wiring pattern: one `ConfigValues` per feature module plus a dedicated debug aggregator, all sharing the same `LocalConfigValueProvider`.
- The plugin's ProGuard-rules generation task is renamed from `generateProguardRules` to `generateFeaturedProguardRules` to avoid name collisions with other plugins. (#190)
- User documentation moved from the in-repo MkDocs site to the [GitHub Wiki](https://github.com/AndroidBroadcast/Featured/wiki); the `docs/` site and `mkdocs.yml` are removed from the repository. (#193)

### Added

- `ConfigValues.getValueCached(param: ConfigParam<T>): ConfigValue<T>` — non-suspend synchronous reader. Returns the last-written `ConfigValue<T>` from the in-memory cache; the cache is warmed on the first `getValue` / `override` / `fetch` call, and returns `Source.DEFAULT` until then.
- `ConfigValues.isEnabled(param: ConfigParam<Boolean>): Boolean` — non-suspend extension (replaces the former `suspend` variant). Delegates to `getValueCached`; safe to call from Composable functions, `init` blocks, and non-coroutine contexts.

- Featured library plugin now publishes a per-module feature-flag manifest as a consumable Gradle artifact (`featuredManifest` configuration, schema v1). Existing flag-generation pipeline is unchanged. Consumer-side aggregation arrives in a follow-up release.
- New `dev.androidbroadcast.featured.application` Gradle plugin: aggregates `featured-manifest.json` artifacts from project dependencies declared via `featuredAggregation(project(...))` and generates `object GeneratedFeaturedRegistry { val all: List<ConfigParam<*>> }` in `build/generated/featured/commonMain/`. Apply alongside `dev.androidbroadcast.featured` in the application module; wire the output directory into your source set manually (e.g., `kotlin.sourceSets.commonMain.kotlin.srcDir(...)`). Modules declaring `enum` flags also require a regular `implementation(project(...))` dependency in the consumer so the enum class is on the compile classpath; primitive-only modules need only `featuredAggregation(...)`.
- Three KMP sample feature modules — `:sample:feature-checkout`, `:sample:feature-promotions`, `:sample:feature-ui` — each declaring its own flags via the `featured { ... }` DSL. Serves as the canonical multi-module reference.
- `EnumDropdown` component in `featured-debug-ui` for overriding `enum`-typed flags in `FeatureFlagsDebugScreen`; `ConfigParam<E>` now carries `enumConstants: List<E>?` populated by codegen so the debug UI can render the dropdown without reflection.
- `featured-gradle-plugin` lives at the repo root as an included build; `pluginManagement { includeBuild("featured-gradle-plugin") }` in the root `settings.gradle.kts` exposes it to all main-build subprojects without a version coordinate.

### Fixed

- `ConfigValues.observe()` now wraps provider `Flow` collection in `catch` — exceptions thrown by a local or remote provider are routed to `onProviderError` instead of propagating and breaking the observation flow. (#196)
- Restored R8 per-function DCE: ProGuard `-assumevalues` rules now target the actual Kotlin-compiled class name (`GeneratedFlagExtensionsXKt`). The rules were silently no-op since `@file:JvmName` was removed in an earlier PR; unused boolean flags are once again eliminated at shrinking time.
- iOS framework can now `export(project(":sample:feature-*"))` without the K/N `ObjCExportCodeGenerator` crashing — requires `api(project(...))` linkage in the aggregator module so K/N has access to type adapters for generic `ConfigParam<E>` specializations.

### Platform stability

- **Android — Stable.** Public API and behavior are covered by SemVer.
- **iOS (SKIE / Swift DCE) — Preview.** Functional, but the Swift-facing API and the SPM packaging may change in minor releases without a major bump.
- **JVM — Preview.** Functional, but the API may change in minor releases without a major bump.

## [1.0.0-Beta1] - 2026-05-17

### Added

#### Core library

- Core KMP library: `ConfigParam`, `ConfigValue`, `ConfigValues` with reactive `Flow` API
- Explicit initialization mechanism for `ConfigValues` (#98)
- `clear()` method on `LocalConfigValueProvider` interface (#101)
- Graceful error handling when a provider fails (#100)
- Multivariate flag support — `enum` and sealed class `ConfigParam` types (#99)
- SKIE 0.10.10 bridge for Swift interop (coroutines, sealed classes, default arguments)
- Combine `Publisher` support in `FeatureFlags.swift` (#88)
- XCFramework published as Swift Package Manager artifact (#91)

#### Providers

- `InMemoryConfigValueProvider` — built-in in-memory local provider
- `SharedPreferencesConfigValueProvider` — local storage via SharedPreferences
- `DataStoreConfigValueProvider` — local storage via Jetpack DataStore
- `JavaPreferencesConfigValueProvider` — default JVM local provider (#167, #178)
- `NSUserDefaultsConfigValueProvider` for iOS/macOS local storage (#104)
- `FirebaseConfigValueProvider` — remote config via Firebase Remote Config

#### Gradle plugin and code generation

- `featured-gradle-plugin` module — code generation for Kotlin, iOS, and ProGuard (#72, #76, #80, #83, #86)
- Declare flags via Gradle DSL; auto-generate typed extensions and per-function R8 rules
- Enum-typed flags in Gradle DSL (#162)
- Auto-generated `FlagRegistry` initializers per module (#110)
- Auto-wired ProGuard rules into Android builds via AGP Variant API
- Configuration Cache support (Gradle 9+, AGP 9+) (#164)
- E2E integration test for `featured-gradle-plugin`
- `featured-shrinker-tests` — R8 dead-code-elimination verification module (#165)

#### Static analysis

- `featured-lint-rules` Android Lint module with `HardcodedFlagValue`, `UncheckedFlagAccess`, `ExpiredFeatureFlag`, and `InvalidFlagReference` detectors (#141, #176, #181)
- Detekt rules: `@BehindFlag` / `@AssumesFlag` annotations and `InvalidFlagReference` / `UncheckedFlagAccess` rules (#142)

#### Compose and tooling

- `featured-compose` module — `LocalConfigValues` CompositionLocal and `collectAsState` (#73, #78)
- `featured-debug-ui` module — Compose Multiplatform flag override UI (#79)
- `featured-registry` module — declarative flag scanning across modules (#74)
- `featured-testing` module with `FakeConfigValues` and test DSL (#97)

#### Packaging and docs

- Bill of Materials (`featured-bom`) module (#82)
- Maven Central publishing for all modules (#81)
- Dokka API reference generation (#92)
- MkDocs Material documentation website (#96)
- DI pattern documentation for multi-module `ConfigValues` usage (#93)
- `SECURITY.md` with vulnerability disclosure policy (#173)
- GitHub issue templates and pull-request template (#175)

### Changed

- Migrated to AGP 9.1.0 + Gradle 9.4.1 with full KMP plugin support (#135)
- Moved all provider modules under `providers/` directory (#128)

### Removed

- `binary-compatibility-validator` (BCV) plugin from all modules (#150)
- `@LocalFlag` / `@RemoteFlag` annotations from public API

### Fixed

- Swift API: `ConfigParam.description` is now exposed as `.summary` (via `@ObjCName`), avoiding the SKIE-generated `description_` workaround for the `NSObject.description()` collision
- `ConfigValues.observe()` not reacting to remote provider changes
- Xcode build: `JAVA_HOME`, `FRAMEWORK_SEARCH_PATHS`, and Swift module import
- `@MainActor` and `Sendable` conformance in `FeatureFlags.swift` (#85)
- `FirebaseConfigValueProvider.fetch()` now wraps `RuntimeException` in `FetchException` (#151)
- License mismatch: use MIT in all POM declarations (#174)
- Stale artifact IDs in quick-start docs (#179)

[Unreleased]: https://github.com/androidbroadcast/Featured/compare/v1.2.0...HEAD
[1.2.0]: https://github.com/androidbroadcast/Featured/compare/v1.1.1...v1.2.0
[1.1.1]: https://github.com/androidbroadcast/Featured/compare/v1.1.0...v1.1.1
[1.1.0]: https://github.com/androidbroadcast/Featured/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/androidbroadcast/Featured/compare/v1.0.0-Beta1...v1.0.0
[1.0.0-Beta1]: https://github.com/androidbroadcast/Featured/releases/tag/v1.0.0-Beta1
