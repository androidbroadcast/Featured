#!/usr/bin/env python3
"""Profile the real VerifyFeaturedKeys task and sample single-use Gradle daemon RSS."""
import argparse
import csv
from pathlib import Path
import re
import subprocess
import zipfile

from builds import ASSEMBLE, GRADLE, VERIFY, build, isolated, keys, registry
from fixture import HERE, LIBS, MODES, prepare

PROFILE = ["--offline", "--no-build-cache", "--no-configuration-cache", "--profile"]


def durations(project):
    profile = max((project / "build/reports/profile").glob("profile-*.html"), key=lambda f: f.stat().st_mtime_ns)
    rows = re.findall(r'<td[^>]*>([^<]+)</td>\s*<td class="numeric">([^<]+)</td>', profile.read_text())
    result = {}
    for label, value in rows:
        match = re.fullmatch(r"(?:(\d+)m\s*)?([\d.,]+)s", value)
        if match:
            result[label] = int(match[1] or "0") * 60_000 + round(float(match[2].replace(",", ".")) * 1000)
    return result


def classpath(project):
    entries = (project / "app/build/scan-paths.txt").read_text().splitlines()
    files = set(map(Path, entries))
    local = [path for path in files if project in path.parents]
    if len(files) != len(entries) or len(local) != LIBS or not any("activity-" in f.name for f in files):
        raise ValueError(f"Unexpected classpath in {project}")
    classes = []
    external = 0
    for path in files:
        if path.is_dir():
            contents = [f.stat().st_size for f in path.rglob("*.class")]
        elif path.suffix in (".jar", ".zip"):
            with zipfile.ZipFile(path) as jar:
                contents = [entry.file_size for entry in jar.infolist() if entry.filename.endswith(".class")]
        else:
            raise ValueError(f"Unexpected artifact {path}")
        if path not in local:
            external += len(contents)
        classes.extend(contents)
    return len(files), len(classes), external, sum(classes)


def scan(project, n, run):
    log = project.parent / f"scan-{project.name}-{run}.log"
    # --rerun applies to the selected task only. The real input graph and
    # duplicate detection are unchanged, and no APK is built in this measurement.
    _, text = build(project, log, [*PROFILE, "-I", HERE / "scan.gradle", VERIFY, "--rerun"])
    samples = re.findall(r"^VERIFICATION_NS=(\d+)$", text, re.M)
    if len(samples) != 1 or re.search(r"^> Task :feature\d+:compileKotlin$", text, re.M):
        raise ValueError(f"Expected a single verification of prepared inputs in {log}")
    keys(project, n)
    return [round(int(samples[0]) / 1e6, 3), durations(project)[VERIFY], *classpath(project)]


def profile(project, n, run):
    log = project.parent / f"profile-{project.name}-{run}.log"
    cmd = [*GRADLE, registry(project.parent), *PROFILE, "--no-daemon", "--info", "clean", ASSEMBLE]
    pid = None
    rss = []
    with log.open("w") as stream, subprocess.Popen(cmd, cwd=project, stdout=stream, stderr=subprocess.STDOUT) as proc:
        while proc.poll() is None:
            if pid is None:
                match = re.search(r"logging from the daemon \(pid: (\d+)\)", log.read_text())
                if match:
                    pid = match[1]
            if pid:
                value = subprocess.run(["ps", "-p", pid, "-o", "rss="], capture_output=True, text=True).stdout.strip()
                if value.isdigit():
                    rss.append(int(value))
            try:
                proc.wait(timeout=0.1)
            except subprocess.TimeoutExpired:
                pass
    text = log.read_text()
    if proc.returncode or not rss or "BUILD SUCCESSFUL" not in text or "Featured IR disabled" in text:
        raise RuntimeError(f"Invalid fresh Gradle daemon profile in {log}\n{text[-800:]}")
    keys(project, n)
    times = durations(project)
    kotlin = sum(times[f":feature{i}:compileKotlin"] for i in range(LIBS))
    return [times["Total Build Time"], times["Configuring Projects"], times["Task Execution"],
            times[":app:compileReleaseKotlin"], kotlin, times[":app:minifyReleaseWithR8"],
            times[VERIFY] if project.name != "plain" else "", max(rss), len(rss)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--sizes", type=int, nargs="+", choices=(10, 50, 100, 1000), default=[50])
    parser.add_argument("--scans", type=int, default=6)
    parser.add_argument("--profiles", type=int, default=3)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    if min(args.scans, args.profiles) < 0 or not (args.scans or args.profiles):
        parser.error("Choose a positive number of scans or profiles")
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=False)
    with (out / "scan.csv").open("w", newline="") as scans, (out / "profile.csv").open("w", newline="") as profiles:
        sw = csv.writer(scans, lineterminator="\n")
        pw = csv.writer(profiles, lineterminator="\n")
        sw.writerow("n,mode,round,action_ms,task_ms,files,classes,external_classes,class_bytes".split(","))
        pw.writerow(("n,mode,round,total_ms,configuration_ms,execution_ms,app_kotlin_ms,library_kotlin_sum_ms,"
                     "r8_ms,verify_ms,peak_rss_kib,samples").split(","))
        for n in args.sizes:
            work = out / str(n)
            with isolated(work):
                for mode in MODES if args.profiles else MODES[1:]:
                    project = work / mode
                    prepare(project, mode, n)
                    build(project, work / f"prepare-{mode}.log", ["--no-build-cache", "--no-configuration-cache",
                                                                *(["--offline"] if args.offline else []), ASSEMBLE])
                    keys(project, n)
                if args.scans:
                    for run in range(-1, args.scans + 1):
                        for mode in (MODES[1:] if run % 2 else MODES[:0:-1]):
                            row = [n, mode, run, *scan(work / mode, n, run)]
                            print("Scan", *row, flush=True)
                            if run > 0:
                                sw.writerow(row)
                                scans.flush()
                for run in range(1, args.profiles + 1):
                    offset = (run - 1) % len(MODES)
                    for mode in MODES[offset:] + MODES[:offset]:
                        row = [n, mode, run, *profile(work / mode, n, run)]
                        print("Profile", *row, flush=True)
                        pw.writerow(row)
                        profiles.flush()


if __name__ == "__main__":
    main()
