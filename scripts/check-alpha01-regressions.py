#!/usr/bin/env python3
"""Reproduce the five original failures against Android binaries, then optionally verify a local fix."""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "dev/androidbroadcast/featured"
TESTS = [
    ROOT / "core/src/commonTest/kotlin" / PACKAGE / "RuntimeTest.kt",
    ROOT / "providers/firebase/src/test/kotlin" / PACKAGE / "firebase/FirebaseConfigValueProviderTest.kt",
]
EXPECTED = {
    "newActiveVersionSupersedesFailedInitializationAcrossSessions": r"candidate=MISSING.*candidate=ERROR",
    "cancelledWaiterCannotLetAnotherActivationOvertakeTheSdkTask": r"activate\(\).*2 matching calls found",
    # Under the old lock the reload can read either map. Even if it reads the new one,
    # the cancelled activation never captured its own map, leaving only two SDK reads.
    "cancelledActivationKeepsPublicationOrderedWithReload": r"expected:<71> but was:<42>|getAll\(\).*needs exactly 3 calls",
    "cancellationDuringCaptureStillPublishesTheCompleteVersion": r"expected:<71> but was:<null>",
    "slowCollectorRetainsDisjointPendingKeysAndDetaches": r"key200\]> but was:<.*key64\]>",
}


def verify(project, repo, offline):
    (project / "gradle").mkdir(parents=True)
    for script in ("settings.gradle.kts", "build.gradle.kts"):
        shutil.copy2(ROOT / "integration/alpha01-regressions" / script, project)
    shutil.copy2(ROOT / "gradle/libs.versions.toml", project / "gradle")
    (project / "gradle.properties").write_text("android.useAndroidX=true\n")
    tests = project / "src/test/kotlin"
    tests.mkdir(parents=True)
    for source in TESTS:
        shutil.copy2(source, tests)
    version = "2.0.0-alpha01"
    command = [ROOT / "gradlew", "--console=plain", "--no-scan", "--no-build-cache", "--max-workers=4"]
    if offline:
        command.append("--offline")
    if repo:
        command.append(f"-PcandidateRepo={repo.as_uri()}")
        version = re.search(r"^VERSION_NAME=(.+)$", (ROOT / "gradle.properties").read_text(), re.M)[1].strip()
    command.extend([f"-PfeaturedVersion={version}", "testDebugUnitTest"])
    for name in EXPECTED:
        command.extend(["--tests", "*." + name])
    log = project / "build.log"
    with log.open("w") as stream:
        result = subprocess.run(command, cwd=project, stdout=stream, stderr=subprocess.STDOUT)
    cases = {}
    for report in (project / "build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
        for case in ET.parse(report).getroot().findall("testcase"):
            name = case.get("name")
            if name in cases or case.find("skipped") is not None or case.find("error") is not None:
                raise RuntimeError(f"Unexpected result for {name} in {report}")
            cases[name] = case.find("failure")
    if set(cases) != set(EXPECTED) or (result.returncode != 0) != (repo is None):
        raise RuntimeError(f"Unexpected build result in {log}\n{log.read_text()[-2000:]}")
    for name, pattern in EXPECTED.items():
        failure = cases[name]
        if repo is None:
            if (failure is None or failure.get("type") != "java.lang.AssertionError"
                    or not re.search(pattern, failure.get("message", ""))):
                raise RuntimeError(f"Expected the specific alpha01 assertion for {name} in {log}")
        elif failure is not None:
            raise RuntimeError(f"Candidate failed {name} in {log}")
    print(project.name, version, len(cases), "passed" if repo else "expected assertion failures", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, help="also check core and Firebase from this isolated Maven directory")
    parser.add_argument("--offline", action="store_true", help="use previously cached external artifacts")
    args = parser.parse_args()
    if args.repo and not args.repo.is_dir():
        parser.error("--repo requires a local Maven repository")
    work = Path(tempfile.mkdtemp(prefix="featured-regressions-"))
    print("Projects and logs:", work, flush=True)
    verify(work / "central", None, args.offline)
    if args.repo:
        verify(work / "candidate", args.repo.resolve(), args.offline)


if __name__ == "__main__":
    main()
