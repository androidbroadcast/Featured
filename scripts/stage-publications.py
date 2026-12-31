#!/usr/bin/env python3
"""Stage and validate the same projects used by the Central workflow. Never upload by default."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

from candidate_version import read_version
from central_release import needs_upload, signatures, verify_public
from publication import PROJECTS, check, verify_graph

ROOT = Path(__file__).resolve().parents[1]
APPROVED_RC = "2.0.0-rc01"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True, help="empty staging directory")
    parser.add_argument("--publish", action="store_true", help="sign and upload in the release workflow")
    parser.add_argument("--promote-rc", type=Path, metavar="PUBLIC_KEYRING",
                        help="promote and verify the approved RC using this public signing key")
    args = parser.parse_args()
    version = read_version(ROOT)
    snapshot = version.endswith("-SNAPSHOT")
    if args.promote_rc:
        check(args.publish and version == APPROVED_RC, f"Automatic promotion is limited to {APPROVED_RC}")
    if args.publish:
        check(version != APPROVED_RC or args.promote_rc, "The RC requires a public keyring and deployment checks")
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
    preview = [*gradle, "--dry-run"]
    if snapshot and not args.publish:
        # Gradle validates snapshot repository credentials even when every task is skipped.
        preview += ["-PmavenCentralUsername=dry-run", "-PmavenCentralPassword=dry-run"]
    graph = subprocess.run([*preview, *central], cwd=ROOT, text=True, stdout=subprocess.PIPE)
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
    if args.promote_rc:
        signatures(repo, args.promote_rc)
        run = f"{os.environ['GITHUB_RUN_ID']}.{os.environ['GITHUB_RUN_ATTEMPT']}"
        prepared = os.environ.get("FEATURED_PREPARED_RUN") == run
        if needs_upload(version, prepared=prepared, event=os.environ["GITHUB_EVENT_NAME"]):
            # Apply the same promotion policy to the root and included Gradle plugin builds.
            subprocess.run([*gradle, "-PmavenCentralAutomaticPublishing=true",
                            "-PmavenCentralDeploymentValidation=PUBLISHED", "-PSONATYPE_CLOSE_TIMEOUT_SECONDS=3600",
                            *central], cwd=ROOT, check=True)
        with TemporaryDirectory(prefix="featured-central-") as directory:
            verify_public(ROOT, repo, Path(directory), args.promote_rc)
    elif args.publish:
        subprocess.run([*gradle, *central], cwd=ROOT, check=True)


if __name__ == "__main__":
    main()
