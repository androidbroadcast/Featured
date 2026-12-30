# Featured 2.0 toolchains

Start with the recommended row for your target. Each row is a combination tested
together. A newer compiler, plugin or SDK needs its own consumer run.

| Consumer | Gradle | JDK | Kotlin | AGP | Android SDK or Apple toolchain |
|---|---|---|---|---|---|
| Android minimum, headless | 9.1.0 | 17 | 2.3.0 | 9.0.0 | minSdk 23, compileSdk 36 |
| Android recommended, including Inspector | 9.4.1 | 17 | 2.4.21 | 9.2.1 | minSdk 23, compileSdk 37, Build Tools 37.0.0 |
| JVM minimum | 9.0.0 | 17 | 2.3.0 | — | JDK 17 bytecode |
| JVM/Desktop recommended | 9.4.1 | 17 | 2.4.21 | — | JDK 17 bytecode |
| iOS minimum | 9.4.1 | 17 | 2.4.21 | — | Apple Silicon, Xcode 26.4.1 |
| iOS recommended | 9.4.1 | 17 | 2.4.21 | — | Apple Silicon, Xcode 26.6 |

The iOS rows use the Kotlin/Native targets `iosArm64` and `iosSimulatorArm64`.
The [shared test module](../integration/maven-local/shared/build.gradle.kts) also
applies AGP 9.2.1 for its Android target. The optional SwiftPM binary declares
iOS 16 in [Package.swift](../Package.swift). The sample app has its own deployment target.
The JVM minimum exercises a console consumer. A Compose UI has additional requirements.

The optional [Inspector](../featured-inspector/README.md) includes Compose Multiplatform
1.12.2 and requires Android compileSdk 37. Its Android package is a debug dependency.
The [headless editor](../featured-overrides/README.md) can use compileSdk 36. Check
the minimum SDK of the chosen SDK adapter and of the rest of the app separately.
Use AGP built-in Kotlin for Android applications and `com.android.kotlin.multiplatform.library`
for the KMP Android target. Android `targetSdk` remains an application decision.

## Optional Kotlin IR

The [IR extension](../featured-gradle-plugin/src/main/kotlin/dev/androidbroadcast/featured/gradle/CompilerSupport.kt)
runs only with **Kotlin 2.4.21**. With 2.3.0 or even 2.4.20 the plugin skips the
compiler artifact, logs the following warning and compiles the generated getters.

```text
Featured IR disabled for Kotlin 2.4.20 (tested with 2.4.21). Generated readers still work.
```

Set `compilerPlugin { enabled = false }` inside `featured` to opt out explicitly.
A fallback preserves runtime semantics. Verify actual branch removal against
[the optimized binary](specs/2.0/removal.md) on the toolchain you ship.

## Compatibility after 2.0

- **Android is stable.** Public binary signatures are [checked in CI](specs/api-compat-gate.md).
  Removing an API, breaking source compatibility or changing behavior in a way that
  requires migration needs a major release. An additive API needs a minor release.
  The signature check alone cannot detect behavior changes.
- **iOS and JVM/Desktop are preview.** Their platform-specific APIs can change in
  a minor release, including the Swift interop surface. A change to shared code that
  also breaks the Android API still follows the Android policy.
- Keep the two Gradle plugins, generated declarations, consumer BOM and runtime
  on the same release. Recompile all producers when changing the toolchain or Featured version.
  See [versioning and stability](../CONTRIBUTING.md#versioning-policy).

## Reproduce

Use the repository wrapper, JDK 17, Android platforms 36 and 37.0, and a fresh
repository. Run from the checkout under test. The first step also checks the
publication graph, both plugin markers and each variant's metadata.

```sh
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
python3 -B scripts/check-consumer.py --repo "$repo" --compatibility-only
```

For all consumers including the six Android variants, Inspector and JVM profile
tests, use `--compatibility` in place of `--compatibility-only`. On Apple Silicon
with both Xcode installations and simulator runtimes, run the full suite with

```sh
DEVELOPER_DIR=/Applications/Xcode_26.6.app/Contents/Developer \
  python3 -B scripts/check-consumer.py --repo "$repo" --compatibility --ios \
    --minimum-xcode /Applications/Xcode_26.4.1.app/Contents/Developer
```

The [CI workflow](../.github/workflows/ci.yml) runs the matrix in **Independent consumers
and toolchain matrix**. Look for `PASS Android and JVM toolchains` and the two
`PASS Xcode` lines. Each Apple check compiles for the device and runs the generated
getter on a simulator with fresh outputs. The Android checks include an intentional
Inspector failure at compileSdk 36 and a successful QA build at 37. The unsupported
Kotlin checks verify the complete diagnostic and execute a generated reader.
[CI results on develop](https://github.com/androidbroadcast/Featured/actions/workflows/ci.yml?query=branch%3Adevelop)
include the native runtime tests and sample app in a separate job. Both jobs must pass for **Build iOS**.
