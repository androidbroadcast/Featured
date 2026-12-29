"""Select CI jobs from the tree changes introduced by a PR merge commit."""
import os
import subprocess
from pathlib import PurePosixPath

JOBS = ("test", "android", "ios", "lint", "api")
ALL = frozenset(JOBS)


def checks(path: str) -> set[str]:
    parts = PurePosixPath(path).parts
    lint = {"lint"} if path.endswith((".kt", ".kts")) else set()
    # Sources and resources may include Markdown used as test data.
    if "src" not in parts and (
        path.endswith(".md")
        or path.startswith((".github/ISSUE_TEMPLATE/", ".claude/"))
        or (len(parts) == 2 and parts[0] == "sample" and path.endswith(".png"))
    ):
        return set()
    if path.startswith("featured-swift-dce-tests/src/") or path == "iosApp/Configuration/Release.xcconfig":
        return lint | {"test", "ios"}
    if path.startswith(("iosApp/", "sample/ios-app/src/")) or path in {
        "Package.swift", ".swiftlint.yml", ".github/scripts/test-sample-ios.sh",
        ".github/scripts/test-swift-release.sh", ".github/scripts/swift-release.py",
        ".github/scripts/publish-swift-asset.sh",
    }:
        return lint | {"ios"}
    if path.startswith("integration/"):
        # Android checks R8 and version pins. The Mac also builds standalone consumers.
        return lint | {"android", "ios"}
    if "/api/android/" in path and path.endswith(".api"):
        return {"api"}
    if path.startswith(("sample/android-app/src/", "sample/desktop/src/", "sample/debugTest/", "sample/releaseTest/")):
        return lint | {"android", "test"}
    if path.startswith(("providers/appmetrica/src/", "providers/sharedpreferences/src/")):
        return lint | {"android", "test", "api"}
    if path.startswith("docs/specs/2.0-alpha01/fixtures/"):
        return {"android", "test"}
    if path == "scripts/verify-ir.sh":
        return {"test"}
    if path.startswith(("scripts/prepare-android-r8", "scripts/probe-android-r8", "scripts/android_r8")):
        return {"android"}
    if path.startswith("scripts/tests/") or path in {"scripts/verify-android-r8.py", "scripts/check-firebase-live.py"}:
        return {"android"}  # prepare-android-r8.sh runs the Python tests.
    if path in {
        "scripts/check-consumer.py", "scripts/check-publications.py", "scripts/check-alpha01-regressions.py",
        "scripts/verify-application-policies.py", "scripts/verify-flag-removal.py",
    }:
        return {"ios"}
    if path in {"scripts/verify-sample-policies.py", "scripts/android_dex.py"}:
        return {"android", "ios"}
    if "/src/" in path:
        source_set = path.split("/src/", 1)[1].split("/", 1)[0]
        if source_set in {"iosMain", "iosTest", "iosDebug", "iosSimulatorArm64Test", "iosArm64Test"}:
            return lint | {"ios"}
        if source_set == "androidTest":
            return lint | {"android"}
        if source_set in {"jvmTest", "test", "testDebug", "testRelease", "jvmDistributionTest"}:
            return lint | {"test", "android"}
        if source_set == "commonTest":
            return lint | {"test", "android", "ios"}
    # Shared code, Gradle inputs, CI itself and unknown files are conservative.
    return set(ALL)


def select(paths: list[str]) -> set[str]:
    selected = set()
    for path in paths:
        selected.update(checks(path))
    return selected


def merge_changes(base: str) -> list[str]:
    # The first parent is the base used to produce GitHub's tested merge tree.
    parent = subprocess.check_output(["git", "rev-parse", "HEAD^1"], text=True).strip()
    if parent != base:
        raise ValueError("Unexpected PR base")
    raw = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z", parent, "HEAD", "--"])
    return [os.fsdecode(name) for name in raw.split(b"\0") if name]


if __name__ == "__main__":
    try:
        selected = select(merge_changes(os.environ["PR_BASE"]))
    except (OSError, KeyError, ValueError, subprocess.CalledProcessError) as error:
        print(f"::warning::Cannot classify PR. Running all checks ({error}).")
        selected = ALL
    print("Selected:", ", ".join(sorted(selected)) or "no Gradle or Xcode jobs")
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        for job in JOBS:
            print(f"{job}={str(job in selected).lower()}", file=out)
