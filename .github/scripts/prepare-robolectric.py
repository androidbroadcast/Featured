#!/usr/bin/env python3
"""Stage verified Robolectric dependencies on hosted Linux runners. Never retry a test failure."""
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


def versions():
    import tomllib

    return tomllib.loads(Path("gradle/libs.versions.toml").read_text())["versions"]


def checksums(filename, names):
    lines = (Path(".github/actions/robolectric-sdks") / filename).read_text().splitlines()
    pins = {name: digest for digest, name in (line.split() for line in lines)}
    if len(lines) != len(names) or names != pins.keys():
        raise ValueError(f"Update {filename} to match the version catalog")
    return pins


def expected_sdks():
    catalog = versions()
    names = {f"android-all-instrumented-{catalog[key]}.jar" for key in ("robolectricSdk34", "robolectricSdk35")}
    return checksums("jdk17.sha256", names)


def verify(directory, pins):
    if directory.is_symlink() or {p.name for p in directory.iterdir()} != pins.keys():
        raise ValueError(f"Unexpected Robolectric files in {directory}")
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


def download_native(path, output):
    # A long Retry-After can outlive curl's per-request --max-time. Stop retries
    # after two minutes and allow one final transfer to finish within three.
    for origin in ("https://repo.maven.apache.org", "https://maven-central.storage-download.googleapis.com"):
        url = f"{origin}/maven2/{path}"
        print(f"Downloading {url}", flush=True)
        result = subprocess.run(
            ["curl", "--fail", "--silent", "--show-error", "--retry", "2", "--retry-delay", "30",
             "--retry-max-time", "120", "--connect-timeout", "15", "--max-time", "180",
             "--output", output, "--write-out", "%{http_code}", url],
            stdout=subprocess.PIPE, text=True, timeout=315,
        )
        # curl can return exit code zero when Retry-After exceeds --retry-max-time.
        if result.stdout == "429":
            print(f"{origin} rate limited {path}", flush=True)
            continue
        result.check_returncode()
        if result.stdout != "200":
            raise ValueError(f"Unexpected HTTP {result.stdout} for {url}")
        return
    raise RuntimeError(f"All sources rate limited {path}")


def stage_native(repository, restored):
    module = "nativeruntime-dist-compat"
    version = versions()["robolectricNative"]
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+)+", version):
        raise ValueError(f"Invalid native runtime version: {version}")
    pins = checksums("native.sha256", {f"{module}-{version}.{ext}" for ext in ("pom", "jar")})
    path = Path("org", "robolectric", module, version)
    target = repository / path
    if not restored:
        repository.mkdir()
        target.mkdir(parents=True)
        for name in pins:
            download_native(path / name, target / name)
    # Reject extra versions, metadata and links before exposing any repository to Gradle.
    parent = repository
    for part in path.parts:
        if parent.is_symlink() or set(parent.iterdir()) != {parent / part}:
            raise ValueError(f"Unexpected native repository contents: {parent}")
        parent = parent / part
    verify(target, pins)


if __name__ == "__main__":
    if len(sys.argv) == 1:
        sys.exit(prepare())
    if sys.argv[1] == "--native":
        cache_dir, cache_hit = sys.argv[2:]
        stage_native(Path(cache_dir), cache_hit == "true")
        sys.exit(0)
    cache_dir, cache_hit = sys.argv[1:]
    sys.exit(stage(Path(cache_dir), cache_hit == "true", Path("build/robolectric"), expected_sdks()))
