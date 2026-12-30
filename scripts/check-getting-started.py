#!/usr/bin/env python3
"""Build the Android project verbatim from the getting started guide."""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree

from candidate_version import check_featured_pins

ROOT = Path(__file__).resolve().parents[1]
FILES = ("settings.gradle.kts", "build.gradle.kts", "gradle.properties", "src/main/AndroidManifest.xml",
         "src/main/kotlin/example/checkout/Checkout.kt", "src/test/kotlin/example/checkout/CheckoutTest.kt")
POLICY = {
    "debug": "DYNAMIC local(default=true)",
    "staging": "DYNAMIC remote(checkout_enabled, RemoteRequired, default=true)",
    "release": "OFF force(false)",
}


def prepare(directory, repo):
    text = (ROOT / "docs/getting-started.md").read_text()
    version = re.search(r"Use \*\*([0-9A-Za-z.-]+)\*\* for both Gradle plugins", text)[1]
    blocks = re.findall(r"^```\w+\n(.*?)^```$", text, flags=re.MULTILINE | re.DOTALL)
    if len(blocks) != len(FILES) + 1:
        raise ValueError("Check the files and example command in the getting started guide")
    for path, snippet in zip(FILES, blocks):
        output = directory / path
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(snippet)
    check_featured_pins(directory, version)
    shutil.copytree(ROOT / "gradle/wrapper", directory / "gradle/wrapper")
    shutil.copy2(ROOT / "gradlew", directory)
    if repo:
        settings = directory / "settings.gradle.kts"
        source = settings.read_text()
        if source.count("mavenCentral()") != 2:
            raise ValueError("Check both repository lists")
        settings.write_text(source.replace("mavenCentral()", f"""exclusiveContent {{
            forRepository {{ maven("{repo.resolve(strict=True).as_uri()}") }}
            filter {{ includeGroupAndSubgroups("dev.androidbroadcast.featured") }}
        }}
        mavenCentral()"""))
    tasks = ["testDebugUnitTest", "testStagingUnitTest", "testReleaseUnitTest", "assembleRelease"]
    if blocks[-1].split() != ["./gradlew", *tasks]:
        raise ValueError("Check the test tasks in the guide")
    return tasks


def verify(build):
    for variant, expected in POLICY.items():
        directory = build / f"test-results/test{variant.title()}UnitTest"
        cases = [case for result in directory.glob("TEST-*.xml")
                 for case in ElementTree.parse(result).iter("testcase") if case.get("name") == "selectedProfile"]
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ("skipped", "failure", "error")):
            raise ValueError(f"Expected a passing checkout test in {directory}")
        policy = (build / f"featured/{variant}/policy.txt").read_text()
        if f"CheckoutFlags.newCheckout [checkout.enabled] {expected}" not in policy:
            raise ValueError(policy)
        print(f"PASS {variant}: {expected}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, help="override Featured resolution with a local candidate stage")
    args = parser.parse_args()
    work = Path(tempfile.mkdtemp(prefix="featured-guide-"))
    print("Guide project:", work, flush=True)
    tasks = prepare(work, args.repo)
    subprocess.run(["./gradlew", *tasks, "--no-build-cache", "--max-workers=3"], check=True, cwd=work)
    verify(work / "build")
