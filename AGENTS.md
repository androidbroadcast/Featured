# Featured repository guide

## Contract and scope

Featured 2.0 provides typed configuration for Android, iOS and JVM/Desktop. Start with [the alpha specification](docs/specs/2.0-alpha01/02-spec.md), [resolver table](docs/specs/2.0-alpha01/01-domain.md), [testing contract](docs/specs/2.0-alpha01/03-testing.md) and [acceptance criteria](docs/specs/2.0-alpha01/04-acceptance.md). The alpha contract supersedes the older scope, alias, warm-up, build-type and default-stripping designs. The [integration guide](docs/specs/2.0-alpha01/07-integration.md) and [API reference](docs/specs/2.0-alpha01/08-api.md) describe the published alpha01. For this branch use the [2.0 guide](docs/getting-started.md), [public API](docs/specs/2.0/public-api.md) and [version catalog example](integration/version-catalog/README.md).

Read root and relevant module `CLAUDE.md`, [CONTRIBUTING.md](CONTRIBUTING.md) and the actual build scripts. Follow [.claude/rules/ast-index.md](.claude/rules/ast-index.md) for navigation. Use the symbol, usage and outline queries first and update the index after branch or source changes. Keep text searches scoped and omit generated output unless checking it directly.

## Development commands

Use the repository Gradle Wrapper with JDK 17. Shared dependency versions live in `gradle/libs.versions.toml`. Gradle itself is pinned in `gradle/wrapper/gradle-wrapper.properties`. The alpha libraries compile with the project Kotlin compiler and target the Kotlin 2.3 language level. The optional IR plugin tracks the exact tested compiler. Keep the existing AGP built-in Kotlin and KMP Android plugins.

Run the relevant checks while iterating and the full applicable set before submitting changes.

```sh
./gradlew test jvmTest :featured-gradle-plugin:test :featured-shrinker-tests:test
./gradlew checkAndroidApi :android-api-compat:test
./gradlew spotlessCheck
./gradlew assembleDebug lint
./gradlew :sample:android-app:assembleRelease :sample:android-app:assembleDebugAndroidTest \
  :providers:firebase:assembleDebugAndroidTest
bash scripts/verify-ir.sh
./gradlew :core:koverVerify :legacy-core:koverVerify \
  :providers:datastore:koverVerify :providers:sharedpreferences:koverVerify \
  :providers:firebase:koverVerify :providers:appmetrica:koverVerify \
  :featured-compose:koverVerify :featured-testing:koverVerify :featured-overrides:koverVerify
```

- `test` selects traditional JVM and Android unit tests. Include KMP `jvmTest` and the separate included Gradle plugin test task explicitly.
- Run `./gradlew spotlessApply` for formatting. Root Spotless scans Kotlin and Kotlin DSL files outside build directories. Keep temporary consumers and nested worktrees outside the checkout.
- For a focused change use `./gradlew :core:jvmTest --tests 'dev.androidbroadcast.featured.RuntimeTest'`, `:featured-testing-junit4:test`, `:sample:desktop:jvmTest` or the actual module test task.
- Inspect [CI](.github/workflows/ci.yml) and [Android API baselines](docs/specs/api-compat-gate.md). Review public signature changes and use `updateAndroidApi` only for intentional changes. CI checks the committed baselines.
- Preserve the line coverage gates. Core and legacy core use 90%, DataStore 70%, SharedPreferences 80%, Firebase 95%, AppMetrica 70%, Compose 65%, testing 80% and overrides 80%.
- Keep `ANDROID_HOME` or `ANDROID_SDK_ROOT` configured. Building a test APK does not execute it. Run `CheckoutUiTest` and `OfflineFirebaseSdkTest` on an available test emulator through AndroidJUnitRunner. The Firebase instrumentation APK has INTERNET removed. Never commit credentials or upload the fixture templates.

On macOS with Apple Silicon and Xcode also run the following.

```sh
./gradlew :core:iosSimulatorArm64Test :providers:nsuserdefaults:iosSimulatorArm64Test \
  :featured-overrides:iosSimulatorArm64Test :featured-compose:iosSimulatorArm64Test \
  :featured-testing:iosSimulatorArm64Test :featured-inspector:iosSimulatorArm64Test \
  :sample:shared:iosSimulatorArm64Test
./gradlew :core:linkDebugFrameworkIosSimulatorArm64 :core:linkDebugFrameworkIosArm64 \
  :providers:datastore:linkDebugFrameworkIosSimulatorArm64 \
  :providers:datastore:linkDebugFrameworkIosArm64
./gradlew :featured-swift-dce-tests:test -PrequireSwiftDce=true
swiftlint lint --strict --config .swiftlint.yml
bash .github/scripts/test-sample-ios.sh
```

For an isolated simulator set, use the device manager to run each `linkDebugTestIosSimulatorArm64` output and pass the allocated ID as `IOS_SIMULATOR_UDID` to the Xcode script. The script accepts `SIMLOCK_IOS_DEVICE_SET` on Xcode 27. The supported Apple targets are `iosArm64` and `iosSimulatorArm64`. Preserve the Kotlin/Native out-of-process compiler configuration. The release xcconfig inherits its conditions without flag-derived defaults.

## Publication verification

Keep `VERSION_NAME` in the root `gradle.properties`. The included plugin build reads that version. Preserve both plugin markers and the existing publishing infrastructure. Use the [isolated publication commands](CONTRIBUTING.md#check-the-20-publication-bundle) to test the candidate, including the guarded local publication and both verification scripts. To verify the [published release candidate](docs/releases/2.0.0-rc01/consumers.md), use the corresponding verification sources and resolve Featured exclusively from Maven Central in an independent consumer.

The consumer script stages clean standalone projects and logs in a temporary directory. Add `--ios` on a macOS host with an available standard simulator. Pass the same isolated repository as `-Dmaven.repo.local=...` for publication and `--repo ...` for both scripts. The consumer tests plugin resolution, both styles of DSL, Android variants, AAR and JVM key validation, fallback compilers, IR bytecode, DEX contents, classpaths, build cache and configuration cache. Its intentional negative cases must produce the expected diagnostics. Keep source substitution confined to the in-repository sample.

## Module map

- `:core` owns immutable declarations, resolution, live readers, snapshots and provider contracts. `:providers:firebase` adapts Android Remote Config.
- `:featured-overrides` contains the mutable QA API, headless editor, coordinator and file storage. Attach one application-scoped coordinator to all accounts using a store. Production must work with this artifact absent.
- `:featured-compose` provides common Compose Runtime adapters. `:featured-inspector` is the optional Compose Multiplatform debug screen. In Android apps, `inspector { enableFor("debug") }` adds the UI, overrides and generated group bindings only to selected variants. `:featured-testing` owns portable helpers. `:featured-testing-junit4` owns the JUnit installation rule.
- `featured-gradle-plugin/` is an included build. `:featured-compiler-plugin` is the Kotlin IR extension. `:featured-bom` aligns the consumer libraries.
- `sample/feature-*/` owns example flags. `:sample:shared` contains a local demo provider and common UI. `:sample:android-app`, `:sample:ios-app` and `:sample:desktop` apply the same profiles from `sample/build-logic/`. `iosApp/` embeds the iOS framework. See [sample checks](sample/README.md#verify-the-sample).
- `:legacy-core` keeps earlier providers, `:featured-debug-ui` and `:featured-platform` buildable during the transition. They share package names with alpha core and must stay outside the same consumer graph.
- Preserve lint and detekt registrations, Android API build logic, Swift and R8 regression tests. Standalone shrinker fixtures exercise the optimizers. The alpha plugin generates no assume-values rules for defaults.

## Architecture and tests

- Declare flags in a required group in Gradle Kotlin DSL. Use exact Android variant names or declared KMP targets of the owning module. Plain JVM supports base declarations. Groups default to internal. Expose a shared group explicitly with `FeaturedVisibility.PUBLIC` and an API dependency on core.
- A key has one owner even if the other declaration is textually identical. A repeated path to one producer is valid. Several application keys may read one remote key. Validate before packaging against the selected artifact graph. Keep Gradle inputs provider-backed and configuration-cache safe. Avoid inspecting adjacent project models during configuration.
- Generate source directories directly via AGP or Kotlin APIs. Do not add a runtime registry or use reflection for lookup. Keep IR optional. Fold only annotated generated getters with an active `forceFor`, evaluating the receiver exactly once. Dynamic defaults, `DefaultOnly` and flags without remote keys stay dynamic.
- The [2.0 branch contract](docs/specs/2.0/README.md) supersedes alpha01 for Boolean reads and application profiles. Bind catalog flags at the final Android, iOS or Desktop output. Run [the binary checks](docs/specs/2.0/removal.md#проверка-готовой-библиотеки) with IR on and off. Never specialize a shared producer for one consumer.
- `Featured.create` prepares state asynchronously. Synchronous reads consult memory. Resolve force, then override, then the declared policy. No implicit network operations, polling, TTL or application-wide singleton. Preserve coroutine cancellation and unsupported operation semantics.
- The application owns the provider. Publish whole immutable versions. Snapshots must survive session close. Observers deduplicate by value. Exercise races using controlled barriers and cover the initial frame when an account or parameter changes.
- Use `testConfigValues { set(param, value) }` for a single decision and `TestRemoteConfig` for real resolver tests. Install `FeaturedRule` after DI setup and before Activity launch. Never add either testing artifact to production.
- Put shared contracts in `commonTest`, JVM-specific checks in `jvmTest`, native storage tests in `iosTest`, Android unit tests in `test` and device tests in `androidTest`. Prefer `kotlin.test`, `runTest`, Turbine, MockK for SDK seams and Robolectric for SharedPreferences. Use camelCase names in shared and native tests.

## Code and contribution conventions

Use explicit visibility and return types for public API. Write comments and KDoc in English. Follow Spotless, ktlint and SwiftLint. Keep Android lint aligned with the catalog's AGP version. Keep examples, docs and the changelog aligned with changes. Use [the PR checklist](.github/pull_request_template.md) and target `develop` for feature work. Follow CONTRIBUTING for release procedures and version policy. The Android ABI gate does not decide the release number. Keep this guide concise, current and below 400 lines.
