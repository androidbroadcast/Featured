# Featured 2.0.0-rc01 release rehearsal

This procedure covers the prerelease `v2.0.0-rc01`. Stable promotion requires a
separate release decision. Preserve the existing GitHub Latest release.

Use the [RC01 release record](https://github.com/androidbroadcast/Featured/wiki/V2-RC01-Release)
for the verified revisions, workflow runs, artifact checks, recovery attempts
and outstanding manual steps. Update the record after each operation. The
tagged instructions stay on the release commit.

## Verified sources

The [preparation PR](https://github.com/androidbroadcast/Featured/pull/434)
landed on [develop](https://github.com/androidbroadcast/Featured/commit/65f31053556b5a2c1709a5e1052350577be8e8bc).
The [release merge](https://github.com/androidbroadcast/Featured/commit/817ba6735160668406cd8792e6d1f551c5cd1acb)
on `main` had the same tree. [Swift preparation 52975107994](https://github.com/androidbroadcast/Featured/actions/runs/52975107994)
produced the exact manifest and the device and simulator XCFramework.
The verified archive SHA-256 is
`3e80c77edc2f3b1631f97ba68a75bef098cc1faef69fc44858273b1645424481`.

Use the [tagged source](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01)
for the original publication commands. For independent verification from Central,
use the revisions in the [binary report](r8.md) and [consumer report](consumers.md).
[Issue #439](https://github.com/androidbroadcast/Featured/issues/439)
tracks the tagged Swift manifest and the switch to `2.0.0-SNAPSHOT` on
`develop`. Keep public installation examples at `2.0.0-rc01`.

## Publication results

The [tagged manifest](https://github.com/androidbroadcast/Featured/commit/a52bec85ae0bff279695d73122c6c7be62c94572)
passed [CI](https://github.com/androidbroadcast/Featured/actions/runs/52987571728).
On 31 December 2026 the [Central job](https://github.com/androidbroadcast/Featured/actions/runs/52995472974/job/164088376483)
verified 168 detached signatures before upload and again after downloading
the public files. Both automatic deployments reached `PUBLISHED` on their
first attempt. The three Gradle plugin POMs became visible before the
29 root POMs. No recovery upload was needed. The [inventory](central.sha256)
covers all 168 public payloads.

The [Portal submission](https://github.com/androidbroadcast/Featured/actions/runs/52995472960/job/164088376391)
acknowledged a request for approval of `dev.androidbroadcast.featured`.
The log gave no separate approval status for the application ID. At the
first check, both public listings were absent and both Portal marker URLs
returned 404. The [release record](https://github.com/androidbroadcast/Featured/wiki/V2-RC01-Release)
tracks subsequent observations. Maintain both marker POMs in Central and
check the existing submission before considering any Portal retry.

The first three attempts to publish the Swift asset timed out in the macOS
queue without a runner or any executed steps. Before each retry, check the
tag, archive checksum and existing drafts. The [fourth Swift job](https://github.com/androidbroadcast/Featured/actions/runs/52995472974/job/164128300698)
reused the archive from preparation 52975107994. Central was never retried.
The [public asset](https://github.com/androidbroadcast/Featured/releases/download/v2.0.0-rc01/FeaturedCore.xcframework.zip)
matched the original byte for byte. The [GitHub prerelease](https://github.com/androidbroadcast/Featured/releases/tag/v2.0.0-rc01)
went live at 17:21:19 UTC on 31 December 2026. Latest stayed at `v1.2.0`.
A fresh SwiftPM consumer resolved the exact tag revision and successfully
typechecked `import FeaturedCore` against the downloaded simulator library.

## Documentation checks

On 31 December 2026 the [guide check](../../../scripts/check-getting-started.py)
built the six files in the [quick start](../../getting-started.md) verbatim
against Maven Central. All 115 tasks ran. The three unit tests and generated
policies agreed on local debug, remote staging and forced-off release. The
minified release APK built successfully.

The [README examples](../../../README.md) passed Android debug, Android
release and JVM tests. The KMP library also compiled for Android. Across
six APKs, the Compose Inspector appeared only in its debug build. The custom
editor added overrides only to debug. The plain pair and all three release
APKs excluded Inspector, overrides and testing helpers. The guide and
README builds together resolved 38 Featured files across 16 coordinates.
All matched the signed Central inventory.

## Before publication

1. Merge each prerequisite into `develop` through a reviewed diff and successful CI.
   Check the [toolchains](../../toolchains.md), [API checkpoint](../../specs/2.0/public-api.md),
   [build measurements](../../../benchmarks/builds.md) and the agreed budget. Keep the
   physical-device runtime experiment in [#377](https://github.com/androidbroadcast/Featured/issues/377)
   tracked separately. Changes to Swift preparation or the core build script
   run a packaging rehearsal on pull requests. Check the real simulator import
   and manifest verification there. Only a manual run on `main` saves the
   `swift-release` artifact for publication.
2. Update the version, standalone pins and release notes together. Use JDK 17 and
   the repository wrapper. CI stages a complete unsigned set before exercising
   consumers. The [publication contract](../../../CONTRIBUTING.md#check-the-20-publication-bundle)
   describes the ten projects, 32 coordinates and two plugin markers.
3. Check current tags, GitHub releases and both Central Portal deployments before
   any retry. The root build owns 29 publications. The included plugin build owns
   the plugin implementation and two marker POMs. A missing public POM alone cannot
   establish that an upload failed.
4. Follow [the branch procedure](../../../CONTRIBUTING.md#releasing-a-new-version).
   Merge the verified `develop` commit into `main` with a real merge commit.
   Dispatch [Prepare Swift release](../../../.github/workflows/prepare-swift-release.yml)
   on that exact commit. The job computes the archive checksum, updates the
   SwiftPM manifest and resolves a temporary local Git package at the exact
   candidate version. Only the binary target location changes in that copy.
   The check uses the archive SwiftPM extracts and typechecks
   `import FeaturedCore` against the simulator slice. The local commit ID
   belongs to the fixture. The public check below verifies the real tag.
   Save the successful run's `swift-release` artifact with its run ID and hashes.

```sh
version=2.0.0-rc01
tag=v$version
grep -Fx "VERSION_NAME=$version" gradle.properties
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
./gradlew -p gradle/android-api-compat checkPublishedApi -PfeaturedApiRepo="$repo"
python3 -B scripts/check-consumer.py --repo "$repo" --ios --compatibility \
  --minimum-xcode /Applications/Xcode_26.4.1.app/Contents/Developer
python3 -B scripts/verify-application-policies.py --repo "$repo" --ios --negative --panel
python3 -B scripts/verify-application-policies.py --repo "$repo" --ios --ir
```

### Build cost review

The [candidate measurements](../../../benchmarks/results/2026-12-30/rc01.md)
exceeded two of the [14 limits](../../../benchmarks/builds.md#200-rc01-time-budget)
in each series. The first run exceeded the clean and unchanged limits with
IR. The second exceeded the private edit limit with IR and the key rename
limit without IR. The second series used a larger HotSpot code cache for all
three consumers. Keep both results in the release record.

All 504 measured builds produced the expected task and output changes.
The unchanged profiles ran no Kotlin compiler or key index action. The key
edit profiles showed new Gradle configuration and nine compilation tasks.
Include these costs in the prerelease notes. Recheck the time limits on a
quiet host before making any stable performance claim.

## Tag and verify

- Commit only the prepared `Package.swift` as the child of the merge commit, with
  the `Swift-Release-Run` trailer. Check the asset URL, checksum, parent commit,
  preparation run and version before pushing the tag. Never move a published tag.
- On the first RC tag push, [Publish](../../../.github/workflows/publish.yml)
  downloads the preparation artifact **before uploading to Central**. The run must
  be a successful manual preparation on `main` at the tag commit's parent. The
  manifest must match byte for byte and SwiftPM must accept the archive checksum.
  To repeat just this read-only check on a Mac with the local tag checked out, run
  `GITHUB_REPOSITORY=androidbroadcast/Featured TAG=v2.0.0-rc01 bash .github/scripts/publish-swift-asset.sh --verify-prepared`.
- The Central job checks the exact tag, actual Gradle task graph, signed local
  stage, POMs, Gradle metadata and public key.
  The public verification key is exported into runner-local temporary storage.
  A bare `--publish` command for this RC is rejected before Gradle starts.
  The [Central guard](../../../scripts/central_release.py) reads all POMs before
  upload. Only the first runner on the tag push can upload this RC, and only if all 32
  POMs are absent. A preparation from any other run or attempt is rejected.
  The workflow requests automatic promotion of both deployments and waits for
  `PUBLISHED`. It re-downloads every file and detached signature into an empty
  directory, verifies the signatures and runs the same bundle checks again.
- The [Plugin Portal job](../../../.github/workflows/publish-plugin-portal.yml)
  checks the tag commit and version before calling `publishPlugins`. Record the
  actual status of the [library](https://plugins.gradle.org/plugin/dev.androidbroadcast.featured)
  and [application](https://plugins.gradle.org/plugin/dev.androidbroadcast.featured.application)
  listings separately. New IDs can await approval after a successful submission.
  Both marker POMs and their implementation must resolve from Maven Central.
- Once the Central job succeeds, the [asset job](../../../.github/scripts/publish-swift-asset.sh)
  reuses the saved zip, re-downloads the release asset and verifies its checksum before
  publishing the draft with `--prerelease --latest=false`. A [fresh SwiftPM consumer](../../../.github/scripts/test-swift-consumer.sh)
  requests the exact semantic version, verifies its resolved revision against
  the tag and typechecks a Swift import using the downloaded XCFramework.
- Complete the independent consumer checks in [#409](https://github.com/androidbroadcast/Featured/issues/409)
  and the R8 controls in [#408](https://github.com/androidbroadcast/Featured/issues/408).
  Retain the job URLs, toolchains, exact tag SHA, deployment status, checksums and
  remaining human actions in the release record. Carry the tagged manifest back
  to `develop` via a squash PR.

## Recover without duplicating an upload

| Observation | Action |
|---|---|
| macOS queue cancelled before runner assignment | Inspect the attempt on GitHub Actions. Rerun the cancelled job. The preflight checks every prior attempt on the same run and commit. It allows a first upload only if the Central job was cancelled with runner ID zero, no runner name and no steps every time. Incomplete history cannot authorize an upload. The new runner must verify the prepared Swift package again. |
| Central returns 429 or 5xx during a public read | The verifier retries the GET with backoff and honors `Retry-After`. A wait above ten minutes or an exhausted retry window fails the check. Only a definitive 404 means missing. These reads cannot retry an upload. |
| Central timeout or connection loss | Retain both deployment IDs from the original logs. Check each in the Portal. Allow `VALIDATING` or `PUBLISHING` to finish. Inspect validation errors on `FAILED`. If a deployment was staged for manual approval, inspect the exact contents before promoting the existing deployment. |
| 32 POMs public but the job timed out | Rerun the failed job. It skips both uploads, verifies the public files and signatures and allows the dependent Swift job to continue. Missing files are retried for up to one hour. |
| 3 or 29 POMs public, or any other partial result | Stop and compare the missing coordinates with the original deployments. Allow for CDN propagation. Recover or promote only the missing deployment after inspection. For missing marker POMs alone, first check both are absent and their implementation is already public, then review the dedicated [marker recovery workflow](../../../.github/workflows/publish-plugin-markers.yml). Never send the whole bundle again. |
| No public POMs after a runner was assigned | A retry refuses to upload. Inspect the original attempts, including pending and failed deployments, before selecting a recovery path. If nothing was published and an input must change, prepare a separately approved candidate. |
| Invalid signature or unexpected public file | Halt promotion. Compare the public key, artifact digests and Portal inventory. Published Central versions are immutable. Resolve discrepancies before any subsequent candidate. |
| Portal job interrupted | Check the version pages and pending submissions first. Dispatch the Portal workflow only for a confirmed missing submission, using `ref=v2.0.0-rc01` and `version=2.0.0-rc01`. Do not repeat Central publication. |
| Asset or SwiftPM check interrupted | Rerun the failed Swift job. It verifies an existing asset before using it. If the draft has no asset, it retrieves the original preparation artifact. If that artifact expired, use the saved archive and the restore command below. A checksum mismatch stops the job. |

From a checkout of the exact tag, with `archive_dir` pointing to the saved preparation output:

```sh
cmp Package.swift "$archive_dir/Package.swift"
python3 .github/scripts/swift-release.py verify v2.0.0-rc01 "$archive_dir/FeaturedCore.xcframework.zip"
TAG=v2.0.0-rc01 bash .github/scripts/publish-swift-asset.sh --restore "$archive_dir/FeaturedCore.xcframework.zip"
```

The restore operation leaves the draft unpublished. Rerun the Swift job to verify and
publish it. Keep the original archive. Rebuilding can change its digest even from the
same source commit.

## Exercise recovery without publication

```sh
python3 -B -m unittest discover -s scripts/tests -p 'test_central_release.py'
bash .github/scripts/test-swift-release.sh
```

The Python tests simulate complete, absent and split deployments, transport errors,
delayed or missing files, cancelled queues and rejected signatures. The Swift tests use local Git
fixtures and a fake GitHub CLI. They exercise prerelease flags, failed runs, a
wrong source revision or branch, modified manifests, expired artifacts, corrupt
assets and draft retries. A rejected preparation must leave no new draft.
