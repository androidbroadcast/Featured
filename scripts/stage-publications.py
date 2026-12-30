#!/usr/bin/env python3
"""Stage and validate the same projects used by the Central workflow. Never upload by default."""
import argparse
import os
from pathlib import Path
import subprocess
import sys

from candidate_version import read_version
from publication import PROJECTS, check, verify_graph

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True, help="empty staging directory")
    parser.add_argument("--publish", action="store_true", help="sign and upload in the release workflow")
    args = parser.parse_args()
    version = read_version(ROOT)
    snapshot = version.endswith("-SNAPSHOT")
    if args.publish:
        ref = os.environ.get("GITHUB_REF", "")
        if snapshot:
            check(os.environ.get("GITHUB_EVENT_NAME") == "workflow_dispatch", "Expected a manual snapshot build")
        else:
            check(ref == f"refs/tags/v{version}", f"{ref} does not match VERSION_NAME={version}")

    repo = args.repo.resolve()
    repo.mkdir(parents=True, exist_ok=True)
    check(not any(repo.iterdir()), f"Refusing a nonempty publication stage: {repo}")
    gradle = ["./gradlew", "--console=plain", "--max-workers=3", "--no-configuration-cache"]
    if args.publish:
        gradle += ["--no-daemon", "--no-build-cache"]
    central = [f":{project}:publishToMavenCentral" for project in PROJECTS]
    local = [f":{project}:publishToMavenLocal" for project in PROJECTS]

    # Check the real Central task graph without registering a deployment or opening a connection.
    graph = subprocess.run([*gradle, "--dry-run", *central], cwd=ROOT, text=True, stdout=subprocess.PIPE)
    print(graph.stdout, flush=True)
    graph.check_returncode()
    verify_graph(graph.stdout)
    if not args.publish:
        local += ["--init-script", ".github/scripts/maven-local.init.gradle.kts"]
    subprocess.run([*gradle, f"-Dmaven.repo.local={repo}", *local], cwd=ROOT, check=True)
    verify = [sys.executable, "-B", "scripts/check-publications.py", "--repo", str(repo)]
    if args.publish and not snapshot:
        verify.append("--signed")
    subprocess.run(verify, cwd=ROOT, check=True)
    if args.publish:
        subprocess.run([*gradle, *central], cwd=ROOT, check=True)


if __name__ == "__main__":
    main()
