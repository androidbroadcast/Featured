"""Verify Maven Central before uploading and recover a timed-out promotion without a second upload."""
from concurrent.futures import ThreadPoolExecutor
from email.utils import parsedate_to_datetime
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import time
from urllib.error import HTTPError, URLError
from urllib.request import urlopen

from publication import COORDINATES, check

CENTRAL = "https://repo.maven.apache.org/maven2/"


def retry_after(value):
    """Honor either form of the server's Retry-After header for public reads."""
    if not value:
        return 0
    if value.strip().isascii() and value.strip().isdigit():
        return int(value)
    try:
        return max(0, parsedate_to_datetime(value).timestamp() - time.time())
    except (ValueError, TypeError, OverflowError):
        return 0


def fetch(path):
    # Only a definitive 404 means absent. A timeout or rate limit must never authorize an upload.
    requested = 0
    for delay in (0, 5, 20, 60, 120):
        if delay:
            time.sleep(max(delay, requested))
        requested = 0
        try:
            with urlopen(CENTRAL + path.as_posix(), timeout=45) as response:
                check(response.status == 200, f"Unexpected response for {path}: {response.status}")
                return response.read()
        except HTTPError as exc:
            if exc.code == 404:
                return None
            if exc.code < 500 and exc.code != 429:
                raise
            requested = retry_after(exc.headers.get("Retry-After"))
            if requested > 600:
                raise  # Stop this check instead of sending a request earlier than the server permits.
            error = exc
        except (URLError, TimeoutError) as exc:
            error = exc
    raise error


def pom_paths(version):
    return [Path(*group.split("."), module, version, f"{module}-{version}.pom")
            for group, module in sorted(COORDINATES)]


def first_runner():
    """Only queue cancellations with no runner and no steps can precede an initial upload."""
    attempt = int(os.environ["GITHUB_RUN_ATTEMPT"])
    check(attempt >= 1, "Invalid run attempt")
    run = int(os.environ["GITHUB_RUN_ID"])
    repo = os.environ["GITHUB_REPOSITORY"]
    for previous in range(attempt - 1, 0, -1):
        endpoint = f"repos/{repo}/actions/runs/{run}/attempts/{previous}/jobs"
        response = json.loads(subprocess.check_output(["gh", "api", endpoint]))
        jobs = [job for job in response["jobs"] if job["name"] == "Publish to Maven Central"]
        if len(response["jobs"]) != response["total_count"] or len(jobs) != 1:
            return False
        job = jobs[0]
        if (job["run_id"] != run or job["run_attempt"] != previous or job["head_sha"] != os.environ["GITHUB_SHA"]
                or job["status"] != "completed" or job["conclusion"] != "cancelled"
                or job["runner_id"] != 0 or job["runner_name"] != "" or job["steps"] != []):
            return False
    return True


def needs_upload(version, *, prepared, event):
    paths = pom_paths(version)
    with ThreadPoolExecutor(4) as pool:
        missing = [path for path, content in zip(paths, pool.map(fetch, paths)) if content is None]
    print(f"Central already serves {len(paths) - len(missing)}/{len(paths)} POMs at {version}", flush=True)
    if not missing:
        return False
    if len(missing) != len(paths):
        raise ValueError(f"Partial publication. Check both deployments before recovery. Missing: {missing}")
    check(prepared and event == "push",
          "No public POMs on retry. Check the original Central deployments before uploading anything.")
    return True


def signatures(repo, keyring):
    # This keyring contains only the release signing key exported by the workflow.
    keyring = keyring.resolve(strict=True)
    payloads = [path for path in repo.rglob("*") if path.is_file()
                and not path.name.startswith("maven-metadata-") and path.suffix != ".asc"]
    check(payloads, "No payloads to verify")
    with TemporaryDirectory(prefix="featured-pgp-") as home:
        for path in payloads:
            result = subprocess.run(["gpg", "--no-options", "--batch", "--homedir", home, "--no-default-keyring",
                                     "--keyring", keyring, "--status-fd", "1", "--verify", str(path) + ".asc", path],
                                    capture_output=True, text=True)
            check(result.returncode == 0 and "[GNUPG:] VALIDSIG " in result.stdout,
                  f"Signature verification failed for {path}: {result.stderr}")
    print(f"PASS {len(payloads)} detached signatures in {repo}", flush=True)


def download(stage, output, timeout):
    # Derive the inventory from the verified local publications, including the two marker POMs,
    # sources, metadata and Apple resources. Central may serve the deployments at different times.
    check(not output.exists() or not any(output.iterdir()), f"Expected an empty directory: {output}")
    pending = {path.relative_to(stage) for path in stage.rglob("*")
               if path.is_file() and not path.name.startswith("maven-metadata-")}
    check(pending, "Empty stage")
    deadline = time.monotonic() + timeout

    def save(path):
        content = fetch(path)
        if content is None:
            return path
        check(content, f"Empty response for {path}")
        target = output / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(content)

    with ThreadPoolExecutor(4) as pool:
        while pending:
            pending = {p for p in pool.map(save, sorted(pending)) if p is not None}
            if pending:
                remaining = deadline - time.monotonic()
                check(remaining > 0, f"Timed out waiting for {len(pending)} files. First missing: {min(pending)}")
                print(f"Waiting for {len(pending)} public files", flush=True)
                time.sleep(min(60, remaining))


def verify_public(root, stage, output, keyring):
    download(stage, output, timeout=3600)
    signatures(output, keyring)
    subprocess.run([sys.executable, "-B", "scripts/check-publications.py", "--repo", output, "--signed"],
                   cwd=root, check=True)
