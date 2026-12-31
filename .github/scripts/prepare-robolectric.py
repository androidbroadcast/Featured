#!/usr/bin/env python3
"""Stage Robolectric SDKs on hosted runners. Never retry a test failure."""
import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time


def prepare():
    for delay in (0, 30, 120):
        if delay:
            print(f"Central rate limited the SDK download. Retrying in {delay}s.", flush=True)
            time.sleep(delay)
        result = subprocess.run(["./gradlew", "--console=plain", ":prepareRobolectricSdk"],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        print(result.stdout, flush=True)
        if result.returncode == 0:
            return 0
        failures = [line for line in result.stdout.splitlines() if line.startswith("FAILURE:")]
        if failures != ["FAILURE: Build failed with an exception."]:
            break
        cause = result.stdout.partition("* What went wrong:")[2].partition("* Try:")[0]
        # A rate-limited marker lookup can disable Central before Gradle even
        # requests the SDK. Keep the retry scoped to this task and repository.
        if ":prepareRobolectricSdk" not in cause or not (
                "org.robolectric:android-all-instrumented:" in cause or
                "/org/robolectric/android-all-instrumented/" in cause):
            break
        errors = [line for line in cause.splitlines() if "Received status code" in line]
        limited = r"Could not (?:HEAD|GET) 'https://repo\.maven\.apache\.org/maven2/[^']+'\. Received status code 429 "
        if not errors or not all(re.search(limited, line) for line in errors):
            break
    return result.returncode


def expected_sdks():
    import tomllib

    versions = tomllib.loads(Path("gradle/libs.versions.toml").read_text())["versions"]
    names = {f"android-all-instrumented-{versions[key]}.jar" for key in ("robolectricSdk34", "robolectricSdk35")}
    lines = Path(".github/actions/robolectric-sdks/jdk17.sha256").read_text().splitlines()
    pins = {name: digest for digest, name in (line.split() for line in lines)}
    if len(lines) != 2 or len(pins) != 2 or names != pins.keys():
        raise ValueError("Update the JDK 17 SDK checksums to match the version catalog")
    return pins


def verify(directory, pins):
    if directory.is_symlink() or {p.name for p in directory.iterdir()} != pins.keys():
        raise ValueError(f"Unexpected Robolectric SDK files in {directory}")
    for name, digest in pins.items():
        jar = directory / name
        if jar.is_symlink() or not jar.is_file():
            raise ValueError(f"Expected a regular file: {jar}")
        with jar.open("rb") as source:
            if hashlib.file_digest(source, "sha256").hexdigest() != digest:
                raise ValueError(f"SHA-256 mismatch: {jar}")
        print(f"Verified {name} ({digest})")


def stage(cache, restored, source, pins):
    if not restored:
        status = prepare()
        if status:
            return status
        verify(source, pins)
        cache.mkdir()
        for name in pins:
            shutil.copyfile(source / name, cache / name)
    verify(cache, pins)
    return 0


if __name__ == "__main__":
    if len(sys.argv) == 1:
        sys.exit(prepare())
    cache_dir, cache_hit = sys.argv[1:]
    sys.exit(stage(Path(cache_dir), cache_hit == "true", Path("build/robolectric"), expected_sdks()))
