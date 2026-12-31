# Independent consumers of Featured 2.0.0-rc01

[Release tag](https://github.com/androidbroadcast/Featured/releases/tag/v2.0.0-rc01) · [Android binary results](r8.md) · [Toolchains](../../toolchains.md) · [Publication record](runbook.md)

The [consumer checks](../../../scripts/check-consumer.py) and the
[profile matrix](../../../scripts/verify-application-policies.py) build
standalone copies outside the repository. In `--central` mode the settings
reserve both Featured groups for Maven Central. Only test binaries built
by these fixtures use a local file repository. The checks reject Maven
Local and source substitution. The version catalog's included build is
the application's own convention plugin.

## Run the checks

Use the revision that added this report to `develop`. It includes the
verification scripts and pins for the published candidate. A later snapshot
can have different fixture versions.

```sh
git fetch origin develop
revision=$(git log -1 --diff-filter=A --format=%H FETCH_HEAD -- docs/releases/2.0.0-rc01/consumers.md)
test -n "$revision"
work=$(mktemp -d)
git worktree add --detach "$work/source" "$revision"
cd "$work/source"
```

For Android and JVM use JDK 17 with Android SDK 36 and 37 installed. Start
with an empty Gradle home. The scripts print the working directories and
keep the per-build logs there, including the intentional failures.

```sh
export GRADLE_USER_HOME=$(mktemp -d)
python3 -B scripts/check-consumer.py --central --compatibility
python3 -B scripts/verify-application-policies.py --central
python3 -B scripts/verify-application-policies.py --central --ir
python3 -B scripts/check-central-cache.py --gradle-home "$GRADLE_USER_HOME"
```

On Apple Silicon with Xcode 26.4.1 and 26.6 installed, run the
[complete verification](../../../.github/scripts/test-published-consumers.sh).
This also compiles for the device and runs code on the simulator.

```sh
export DEVELOPER_DIR=/Applications/Xcode_26.6.app/Contents/Developer
bash .github/scripts/test-published-consumers.sh
```

## Check the downloaded files

The [SHA-256 inventory](central.sha256) covers the 168 payloads on Maven Central
across the 32 published coordinates. The [release record](https://github.com/androidbroadcast/Featured/wiki/V2-RC01-Release)
links the signature check. To compare the inventory with a local mirror, set
`REPO` to the directory containing `dev/androidbroadcast/featured` and
run from the verification checkout. The command only reads files.

```sh
inventory="$PWD/docs/releases/2.0.0-rc01/central.sha256"
(cd "${REPO:?Set REPO to your Maven mirror}" && shasum -a 256 -c "$inventory")
```

The [download check](../../../scripts/check-central-cache.py) reads the raw
files in the fresh Gradle dependency cache. Gradle can store an AAR or JAR
under its source name. The check matches the digest within the same group,
artifact and version even when the cached filename differs. It requires the
BOM, both plugin markers, the Gradle and compiler plugins and the Android and
JVM core binaries. The Apple job passes `--ios` to require the device and
simulator KLIBs too.

## Results

### Android and JVM on Linux

On 31 December 2026 the full standalone consumer check ran on Linux
6.18.64 x86-64 with Temurin 17.0.21.1. Gradle started with a fresh
dependency cache. Only the wrapper distributions were reused.

- Gradle 9.1.0, AGP 9.0.0 and Kotlin 2.3.0 passed the minimum Android case.
  Gradle 9.0.0 and Kotlin 2.3.0 passed the minimum JVM case.
  The recommended builds used Gradle 9.4.1, AGP 9.2.1 and Kotlin 2.4.21.
- 45 builds succeeded. All 22 deliberate failures produced the expected
  diagnostics. These counts exclude three independent Gradle version checks.
- Both the initial matrix and the clean rerun passed 15 Android tests across
  six variants and two JVM tests. The rerun reused the configuration cache
  and executed 501 of 506 tasks. A separate cache restore recovered both
  the key check and generated QA Inspector bindings.
- All 54 downloaded Featured files across 22 coordinates matched the signed
  release inventory. The [separate R8 checks](r8.md) used their own fresh
  dependency cache.

After the clean build, all six APKs matched the expected classpaths.
The DEX counts describe these builds and may vary with the toolchain.

| Variant | DEX files | Inspector and overrides in APK, compile and runtime classpaths |
|---|---:|---|
| `prodDebug` | 6 | Absent |
| `prodStaging` | 3 | Absent |
| `prodRelease` | 3 | Absent |
| `qaDebug` | 8 | Present |
| `qaStaging` | 3 | Absent |
| `qaRelease` | 3 | Absent |

| Check | Evidence |
|---|---|
| Plugin resolution | `dev.androidbroadcast.featured` and `dev.androidbroadcast.featured.application` marker POMs resolve to the Gradle implementation at `2.0.0-rc01`. |
| Version catalog | The release runtime graph selects the BOM and core at `2.0.0-rc01`. The profile report distinguishes changed and unchanged decisions and reuses the configuration cache. |
| Android | Six variants build. Inspector and overrides occur only in `qaDebug`. Testing and legacy core stay off the compile and runtime classpaths. |
| JVM and Desktop | The command-line consumer reads its target value, observes its fixed decision and evaluates the receiver once. Production dependencies exclude the editor, inspector and testing helpers. |
| Optimizers | The [paired Android products](r8.md) test forced and remote decisions with IR enabled and disabled. A producer stays byte-identical across its consumers. |
| Toolchain bounds | The minimum and recommended configurations build. A different Kotlin compiler reports the fallback to generated readers. Inspector requires compile SDK 37. |

The expected failures include invalid profile rules, missing required
bindings and duplicate keys. Changing a test profile leaves the shared
library and the application's linked policy unchanged.

### Apple Silicon

The [published consumer workflow](../../../.github/workflows/check-published.yml)
runs the standalone projects with Xcode 26.4.1 and 26.6. For each IR mode,
a [Swift caller](../../../integration/policies/Smoke.swift) passes both remote
values to each linked framework on a booted simulator. The checks require
the expected pair of results for fixed-off, fixed-on and dynamic profiles.
The build also links the device framework. See the [release record](https://github.com/androidbroadcast/Featured/wiki/V2-RC01-Release#standalone-consumer-checks)
for the run status.
