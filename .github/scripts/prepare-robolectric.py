#!/usr/bin/env python3
"""Stage Robolectric SDKs once on a cold CI runner. Never retry a test failure."""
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
        errors = [line for line in result.stdout.splitlines() if "Received status code" in line]
        if not errors or not all("Received status code 429 " in line and
                                 "/org/robolectric/android-all-instrumented/" in line for line in errors):
            break
    return result.returncode


if __name__ == "__main__":
    sys.exit(prepare())
