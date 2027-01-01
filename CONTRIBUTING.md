# Contributing to Featured

Thank you for your interest in contributing to Featured!

## Development Setup

Clone the repository and open it in Android Studio or IntelliJ IDEA with the Kotlin Multiplatform plugin installed.

```bash
git clone https://github.com/AndroidBroadcast/Featured.git
cd Featured
./gradlew assemble
```

## Running Tests

Follow [AGENTS.md](AGENTS.md) for all gates. For the local development version,
use the [isolated publication workflow](#check-the-20-publication-bundle).
Validate both Gradle plugin markers, the IR plugin, Android variants and
independent consumers before release. For the published candidate, use the
[matching verification revision and a fresh Gradle home](docs/releases/2.0.0-rc01/consumers.md).
The [three-profile guide](docs/getting-started.md) and
[Android consumer](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog)
use the release pins. The fixtures on `develop` follow its `VERSION_NAME`.
Use the [runtime benchmarks](benchmarks/README.md) and [Gradle and R8 experiments](benchmarks/builds.md) for performance comparisons. Keep generated consumers outside the checkout.

```bash
# JVM/Android, Kotlin Multiplatform JVM, and included Gradle plugin tests
./gradlew test jvmTest :featured-gradle-plugin:test

# Targeted JVM and Android examples
./gradlew :core:jvmTest --tests 'dev.androidbroadcast.featured.RuntimeTest'
./gradlew :providers:sharedpreferences:testDebugUnitTest :providers:datastore:jvmTest

# Core line coverage (minimum 90%)
./gradlew :core:koverVerify :core:koverHtmlReport

# Kotlin/Native tests on macOS with an Apple Silicon iOS simulator
./gradlew :core:iosSimulatorArm64Test :providers:nsuserdefaults:iosSimulatorArm64Test
```

### Robolectric SDKs

The root `:prepareRobolectricSdk` task stages SDK 34 and the system resource
JAR (SDK 35 on JDK 17, SDK 36 on JDK 21) in `build/robolectric/`. AppMetrica,
SharedPreferences and the Android sample consume the same directory through
[a test-only Gradle script](gradle/robolectric.gradle.kts). The test processes
run Robolectric offline. The SDKs stay off the app and provider classpaths.

After one online run, repeat these tests with Gradle offline. A clean removes
the staged directory. Gradle can restore it from its dependency cache.

```sh
./gradlew --offline :providers:appmetrica:testDebugUnitTest --rerun \
  :providers:sharedpreferences:testDebugUnitTest --rerun :sample:android-app:testDebugUnitTest --rerun
```

The two Linux CI jobs [restore the JDK 17 pair](.github/actions/robolectric-sdks/action.yml)
independently of Gradle's dependency cache. Only pushes to `develop` or `main`
can save it. Each job checks the exact file names against the catalog and verifies
both SHA-256 digests before pointing Gradle at the temporary directory through
`FEATURED_ROBOLECTRIC_SDK_DIR`. A damaged entry fails the job. When upgrading
Robolectric, check the new JARs against Maven Central and update
[the checksums](.github/actions/robolectric-sdks/jdk17.sha256) in the same PR.
Changing the checksums selects a new cache key.

On a cache miss the [preparation step](.github/scripts/prepare-robolectric.py)
can retry SDK preparation after 30 and 120 seconds when Maven Central returns
HTTP 429. This includes a rate-limited plugin marker that disables the repository
before the SDK request. Other HTTP errors, build failures and test failures
remain visible.

The same jobs keep Robolectric's transitive native runtime in a separate
[cache](.github/actions/robolectric-sdks/native.sha256). Android Lint needs
the unit-test runtime when it generates a lint model, even before tests run.
On a cold runner, curl downloads the original POM and JAR from Maven Central.
Each file has up to two retries for transient errors, with a 30-second
delay and a two-minute retry window. A transfer can take up to three
minutes. Only a remaining HTTP 429 selects Google's mirror of Maven
Central. Both sources must match the same SHA-256 pins. A corrupt file
fails verification immediately. On a hit, both files are verified again
without a download. The same branch restrictions apply to saving either cache.

Only the hosted jobs set `FEATURED_ROBOLECTRIC_NATIVE_REPO`. Gradle uses
that directory exclusively for `org.robolectric:nativeruntime-dist-compat`.
Other dependencies and local builds keep their usual repositories. On a
Robolectric upgrade check the transitive version with the following command.
Update `robolectricNative` and both SHA-256 pins if it changes.

```sh
./gradlew :providers:appmetrica:dependencyInsight \
  --configuration debugUnitTestRuntimeClasspath \
  --dependency org.robolectric:nativeruntime-dist-compat
```

### Pull request checks

Run `./gradlew spotlessCheck` to reproduce the CI formatting check.
The [Lint job](.github/workflows/ci.yml) can restore a Gradle home after
GitHub has evicted its dependency archive. Pushes to `develop` can rebuild
the Lint cache. PRs only read it. If Maven Central returns HTTP 429 for
every failed plugin classpath download before Gradle runs any task, the
[CI script](.github/scripts/check_spotless.py) retries after 30 and 120
seconds. Formatting violations and other failures stop the job immediately.

The [selector](.github/scripts/pr_checks.py) compares the tested merge tree with its first parent.
A documentation-only PR runs the selector and skips Gradle and Xcode. Keep the required
`Build Android` and `Build iOS` job names in CI even when their jobs are skipped.
A PR that changes several areas runs the union of their checks.

| Example change | CI jobs |
| --- | --- |
| README, guides, sample screenshots | Selector only |
| Android API baseline | Android API compatibility |
| Swift UI in iosApp | Build iOS |
| Sample Android app Kotlin source | Tests & Coverage, Build Android, Lint |
| Standalone integration fixture | Build Android and Build iOS, plus Lint for Kotlin |
| Shared production code, Gradle infrastructure or unknown path | All jobs |

Build iOS requires both the native tests and the independent consumers. The
[toolchain matrix](docs/toolchains.md) covers minimum and recommended versions,
the optional IR fallback and Inspector SDK requirements. The consumer job also
verifies the published Android and JVM artifacts. Check those inputs before
narrowing a rule. The Firebase JSON files under docs are Android test inputs.
A missing diff falls back to all jobs. Direct pushes to CI branches still run the full suite.
CodeQL and Dependency Review have separate PR filters.

Run `python3 -B -m unittest discover -s .github/scripts -p 'test_pr_checks.py'` and
`actionlint .github/workflows/{ci,codeql,dependency-review}.yml` when editing the filters.

## Code Style

The project uses Spotless for formatting. Before pushing, verify:

```bash
./gradlew spotlessCheck
# Auto-fix formatting issues
./gradlew spotlessApply
```

All public declarations must have explicit visibility modifiers (explicit API mode is enabled).
Write all code comments in English.

## Versioning Policy

Featured follows [Semantic Versioning](https://semver.org/) (`MAJOR.MINOR.PATCH`):

| Change type | Version component |
|---|---|
| Breaking API change (removed/renamed public symbol, changed signature) | `MAJOR` bump |
| New public API, new module, new provider | `MINOR` bump |
| Bug fix, performance improvement, documentation update | `PATCH` bump |

### What counts as a breaking change

- Removing or renaming a public class, function, property, or module
- Changing a function signature in a way that requires call-site updates
- Changing the behavior of an existing API in a way that requires migration

Android public signatures are dump-and-checked by `checkAndroidApi`. The modules in that gate are listed in [docs/specs/api-compat-gate.md](docs/specs/api-compat-gate.md). The gate does not compute the version bump.

- A breaking Android signature (removed, renamed, or a signature that requires a call-site update) still requires a `MAJOR` bump.
- An additive Android signature still requires a `MINOR` bump and a baseline update (`updateAndroidApi`). CI does not run that task.
- Review behavioral compatibility separately. A change to the meaning of a persisted Android override requires a major bump even when every public signature stays identical. The [2.0 storage upgrade](docs/upgrade-from-1.2.md) is one example.

## API Stability and Breaking Changes

Featured has **no deprecation or migration window**. Breaking changes are made directly; the version number reflects the impact per the Versioning table above.

- **Android (Stable):** a breaking public-API change (removed/renamed symbol, changed signature) requires a `MAJOR` version bump.
- **iOS (Preview) and JVM (Preview):** iOS and JVM public API may change in a minor release without a major bump; no migration window is provided. Those surfaces are not in the Android dump-and-check.

## Branching Model

| Branch | Role | Merge policy |
|--------|------|--------------|
| `develop` | Integration branch — target of all PRs | Linear history only (squash or rebase merge). Enforced by branch ruleset `required_linear_history`. |
| `main` | Release branch — updated only on releases | Accepts real merge commits (`--no-ff`) pushed directly. No squash restriction. |

| Operation | How |
|-----------|-----|
| Feature / fix PR → `develop` | **Squash merge** (keeps `develop` linear) |
| `develop` → `main` at release time | **Real merge commit** (`git merge --no-ff`), pushed directly to `main` — not via a PR |
| Back-merge `main` → `develop` after release | **Squash-PR** into `develop` (bumps version to next `-SNAPSHOT`, syncs `Package.swift`) |

The real merge on release is intentional: it makes all `develop` commits ancestors of `main`, so history never diverges. Using a squash-PR for `develop` → `main` would collapse those commits and cause `main` to accumulate history that is not in `develop`'s ancestry — requiring periodic manual reconciliation (see issue #226).

## Check the 2.0 publication bundle

Use a fresh, empty directory. From the repository root, with the [build prerequisites](AGENTS.md)
installed, run the same preflight as the macOS consumer job. This command needs no release keys.

```bash
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
python3 -B -m unittest discover -s scripts/tests -p test_publication.py
./gradlew -p gradle/android-api-compat checkPublishedApi -PfeaturedApiRepo="$repo"
python3 -B scripts/check-consumer.py --repo "$repo" --compatibility
python3 -B scripts/verify-application-policies.py --repo "$repo" --negative --panel
python3 -B scripts/verify-application-policies.py --repo "$repo" --ir
```

For the [Apple checks](docs/releases/2.0.0-rc01/runbook.md#before-publication)
use a Mac with Apple Silicon and the supported Xcode versions. For the
[published binary check](docs/releases/2.0.0-rc01/r8.md), use the recorded
revision and `--central`. The two modes have separate repository settings.

[The allowlist](scripts/publication.py) selects ten projects and exactly 32 Maven coordinates.
All use `VERSION_NAME` and group `dev.androidbroadcast.featured` unless specified below.

| Count | Artifacts |
|---:|---|
| 25 | `featured-core`, `featured-compose`, `featured-inspector`, `featured-overrides` and `featured-testing`, each with a root artifact and `-android`, `-jvm`, `-iosarm64` and `-iossimulatorarm64` variants |
| 2 | `featured-firebase-provider` and `featured-testing-junit4` |
| 1 | `featured-bom` aligns the seven libraries above by their root coordinates |
| 2 | `featured-gradle-plugin` and `featured-compiler-plugin` |
| 2 | `dev.androidbroadcast.featured:dev.androidbroadcast.featured.gradle.plugin` and `dev.androidbroadcast.featured.application:dev.androidbroadcast.featured.application.gradle.plugin` |

The script checks Gradle's Central task graph with `--dry-run`, stages those projects in Maven Local,
then checks every POM, Gradle variant, platform link, constraint and declared file digest.
For a development snapshot, Gradle validates the Central credential properties while
constructing the graph. The script supplies placeholders only to the local dry run.
Leave real credentials out of local checks and pull request jobs.
A dependency on a legacy provider in a transitive library fails the check even if the BOM is clean.
The release workflow also requires detached signatures before uploading. Keep the staging directory
separate from any repository populated by consumer fixtures. Avoid unqualified `publishToMavenCentral`
because it selects legacy projects, standalone rules, the old debug UI and platform libraries too.

## Releasing a New Version

Follow the [2.0 RC rehearsal and recovery runbook](docs/releases/2.0.0-rc01/runbook.md) for the approved candidate. Releases are driven by a four-step process. The [publish workflow](.github/workflows/publish.yml) is triggered by a version tag push.

### Step 1 — Prepare the release on `develop`

Update `gradle.properties` to the release version (remove the `-SNAPSHOT` suffix) and update `CHANGELOG.md`. Merge these changes into `develop` via a normal squash-PR.

```properties
# gradle.properties
VERSION_NAME=1.0.0
```

### Step 2 — Merge `develop` into `main` with a real merge commit

Do **not** use a squash-PR here. A squash would collapse `develop`'s commits and cause `main` to diverge from `develop`'s history, requiring periodic manual reconciliation.

```bash
git checkout main && git pull
git merge --no-ff develop -m "Release v1.0.0"
git push origin main
```

`main` has no branch ruleset restrictions — a direct push of a merge commit is allowed.

### Step 3 — Prepare the Swift binary and tag its manifest

Run **Prepare Swift release** on `main` at the merge commit. It builds the XCFramework once and saves its exact bytes alongside the generated manifest. Download the successful run's artifact and commit only that manifest as the next commit on `main`. The tag job checks the parent SHA and the run ID before publishing.

```bash
gh workflow run prepare-swift-release.yml --ref main
# Use the ID of the successful run for this exact main commit.
# Keep this versioned directory in durable release storage until publication succeeds.
archive_dir="$HOME/featured-release-archives/v1.0.0-$RUN_ID"
gh run download "$RUN_ID" -n swift-release -D "$archive_dir"
cp "$archive_dir/Package.swift" .
git add Package.swift
git commit -m "Prepare Swift package for v1.0.0" -m "Swift-Release-Run: $RUN_ID"
git push origin main
git tag v1.0.0
git push origin v1.0.0
```

The tag must start with `v` followed by a semver string (e.g., `v1.0.0`, `v1.2.3-rc1`). Pushing the tag triggers the automated pipeline described below.

A retry reuses and verifies the asset on the draft or published release even after the
Actions preparation run expires. If the Actions archive expires before the first upload,
check out the exact tag, restore the saved zip to the draft, then rerun the failed
XCFramework publication job. The restore command verifies the tagged manifest and the
downloaded asset. Publication and the fresh SwiftPM consumer check run in CI.

```bash
git checkout --detach v1.0.0
TAG=v1.0.0 bash .github/scripts/publish-swift-asset.sh --restore "$archive_dir/FeaturedCore.xcframework.zip"
```

### What the Workflow Does

Pushing a `v*` tag triggers the following automated pipeline:

| Step | Description |
|------|-------------|
| **Publish to Maven Central** | Runs on `macos-latest`, checks the [staged 2.0 bundle](#check-the-20-publication-bundle), signs the selected artifacts with GPG and uploads the deployments to Sonatype Central Portal. Only the exact `v2.0.0-rc01` tag uses automatic promotion and verifies every public signature after promotion. For other release tags use manual promotion of the validated deployments in the Portal UI. The plugin bundle includes the two `*.gradle.plugin` marker POMs. Consumers resolve both IDs from `mavenCentral()` in `pluginManagement.repositories`, even when the Plugin Portal has no listing or returns a 404. |
| **Publish plugin to the Plugin Portal** | Runs `publishPlugins` so the plugin can appear in the Portal catalog after approval. This does not replace the Maven Central markers. A green Portal job does not mean `plugins {}` resolves. |
| **Verify and publish XCFramework** | Checks the prepared archive against the tagged manifest, verifies the downloaded GitHub Release asset before publishing the draft, and imports the exact version in a fresh SwiftPM consumer. Existing assets must match the manifest checksum. Prerelease tags create a GitHub prerelease and preserve the current Latest release. |

SNAPSHOT versions can be published manually via `workflow_dispatch` on the Actions tab (branch-push SNAPSHOT publishing is disabled — the Central Portal namespace does not have SNAPSHOT deployment enabled).

### Step 4 — Back-merge `main` into `develop`

After the tag is pushed and the Swift release job has passed, bring the changes
from `main` back through a dedicated PR into `develop`. Use a temporary branch
for the development version bump. Keep `main` on the release revision.

- Bump `VERSION_NAME` in `gradle.properties` to the next development version (e.g., `1.1.0-SNAPSHOT`).
- Update the matching plugin, BOM and library pins in the standalone fixtures
  under `integration/`. Run `python3 -B -m unittest discover -s scripts/tests -p test_candidate_version.py`
  and the [isolated publication checks](#check-the-20-publication-bundle).
- Copy the exact `Package.swift` from the tagged commit and verify its checksum
  against the public archive. Leave the README, getting started guide and
  release notes pinned to the published version.

Merge this PR as a **squash merge** to keep `develop` linear.

Step 2 already made the reviewed release commit an ancestor of `main`.
Check that the PR diff against the current `develop` contains only the
development version changes and the tagged `Package.swift`. Preserve any
commits that landed on `develop` after the release merge.

### Required GitHub Secrets

The following secrets must be configured in the repository settings under **Settings → Secrets and variables → Actions**:

| Secret | Description |
|--------|-------------|
| `MAVEN_CENTRAL_USERNAME` | Maven Central (Sonatype) username |
| `MAVEN_CENTRAL_PASSWORD` | Maven Central (Sonatype) password or user token |
| `GPG_SIGNING_KEY` | Armored GPG private key used to sign artifacts |
| `GPG_KEY_ID` | Short key ID of the GPG key (last 8 hex characters) |
| `GPG_KEY_PASSWORD` | Passphrase for the GPG private key |

### Version Naming Convention

- Use [Semantic Versioning](https://semver.org/): `MAJOR.MINOR.PATCH`
- The tag name must be the version prefixed with `v` (e.g., tag `v1.0.0` → published version `1.0.0`)
- The tag name must match the `VERSION_NAME` in `gradle.properties` (with the `v` prefix stripped)
- Pre-release versions are supported (e.g., `v1.0.0-rc1`, `v1.0.0-beta2`)
- Development snapshots use the `-SNAPSHOT` suffix (e.g., `1.1.0-SNAPSHOT`) and are published manually via `workflow_dispatch`

## Submitting Changes

1. Fork the repository and create a branch from `develop`.
2. Make your changes in a focused, single-purpose commit or small series of commits.
3. Ensure all tests pass and `spotlessCheck` is clean.
4. Open a pull request against `develop` with a clear description of what changed and why.

## Module Overview

```
featured-compose ──┐
firebase-provider ─┤
datastore-provider ┼──► core
sharedprefs-provider┤
sample ─────────────┘
```

See [README.md](README.md) for a full architecture overview.
