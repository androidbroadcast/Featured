#!/usr/bin/env python3
"""Profile classpath indexing, key checks, unchanged builds, DSL edits and single-use daemon RSS."""
import argparse
import csv
from pathlib import Path
import re
import subprocess
import zipfile

from builds import ASSEMBLE, GRADLE, INDEX, SHRINK, VERIFY, build, check_output, edit, isolated, keys, registry
from builds import GENERATORS, KOTLIN, POLICY, configuration, task_outcomes, validate_tasks
from fixture import HERE, LIBS, MODES, options as fixture_options, prepare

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


def classpath(project, large):
    entries = (project / "app/build/scan-paths.txt").read_text().splitlines()
    files = set(map(Path, entries))
    local = [path for path in files if project in path.parents]
    if len(files) != len(entries) or len(local) != LIBS or not any("activity-" in f.name for f in files):
        raise ValueError(f"Unexpected classpath in {project}")
    if large:
        for dependency in ("appcompat", "material"):
            if not any(re.search(rf"{dependency}-[0-9]", path.name) for path in files):
                raise ValueError(f"Missing {dependency} on the large classpath in {project}")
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


def scan(project, n, run, large):
    log = project.parent / f"scan-{project.name}-{run}.log"
    # --rerun applies to the two selected tasks only. The real input graph and
    # duplicate detection are unchanged, and no APK is built in this measurement.
    _, text = build(project, log, [*PROFILE, "-I", HERE / "scan.gradle", INDEX, "--rerun", VERIFY, "--rerun"])
    indexes = re.findall(r"^INDEX_NS=(\d+)$", text, re.M)
    samples = re.findall(r"^VERIFICATION_NS=(\d+)$", text, re.M)
    if len(indexes) != 1 or len(samples) != 1 or re.search(r"^> Task :feature\d+:compileKotlin$", text, re.M):
        raise ValueError(f"Expected a single verification of prepared inputs in {log}")
    keys(project, n)
    times = durations(project)
    return [round(int(indexes[0]) / 1e6, 3), times[INDEX],
            round(int(samples[0]) / 1e6, 3), times[VERIFY], *classpath(project, large)]


def unchanged(work, n, count):
    if not count:
        return
    for mode in MODES:
        project = work / mode
        featured = mode != "plain"
        with isolated(work):
            for run in range(-1, count + 1):
                log = work / f"unchanged-{mode}-{run}.log"
                elapsed, text = build(project, log, ["--offline", "--no-build-cache", "--configuration-cache",
                                                     "--profile", ASSEMBLE])
                if run <= 0:
                    continue
                if "Starting a Gradle Daemon" in text:
                    raise ValueError(f"Daemon restarted during an unchanged build in {log}")
                configuration(text, "noop", featured, True, log)
                tasks = task_outcomes(text)
                validate_tasks(tasks, "noop", featured, True, log)
                if [task for task in tasks if tasks[task] == "ran"] != [":app:lintVitalRelease"]:
                    raise ValueError(f"Expected only the release lint check to execute in {log}")
                keys(project, n)
                times = durations(project)
                generated = sum(times[task] for task in GENERATORS) if featured else ""
                row = [n, mode, run, elapsed, times["Total Build Time"], times["Startup"], times["Task Execution"],
                       sum(times[task] for task in KOTLIN), times[SHRINK], times[":app:lintVitalRelease"], generated,
                       times.get(INDEX, ""), times.get(VERIFY, ""), times.get(POLICY, "")]
                print("Unchanged", *row, flush=True)
                yield row


def key_edit(project, n, run):
    # Profile instrumentation is excluded from the wall-time series.
    log = project.parent / f"rename-{project.name}-{run}.log"
    edit(project, "key", run)
    _, text = build(project, log, ["--offline", "--no-build-cache", "--configuration-cache", "--profile", ASSEMBLE])
    if run > 2 and "Starting a Gradle Daemon" in text:
        raise ValueError(f"Daemon restarted during a timed key edit in {log}")
    report = keys(project, n)
    if report and f"rule.0.edit{run}" not in report:
        raise ValueError(f"Stale report in {log}")
    check_output(project, "key", run)
    times = durations(project)
    compiled = re.findall(r"^> Task (:[^\s]+:compile(?:Release)?Kotlin)$", text, re.M)
    if ":feature0:compileKotlin" not in compiled or SHRINK not in times:
        raise ValueError(f"Missing compilation or shrinking after rename in {log}")
    return [times["Total Build Time"], times["Configuring Projects"], times["Task Execution"],
            len(compiled), sum(times[task] for task in compiled), times[SHRINK], times.get(INDEX, ""),
            times.get(VERIFY, ""), "reused" if "Reusing configuration cache" in text else "stored"]


def renames(work, n, count):
    # Alternating plugin classpaths in one R8 daemon exhausted HotSpot's code cache.
    # Give each mode its own process and two discarded edits, as in the main series.
    if not count:
        return
    for mode in MODES:
        with isolated(work, mode):
            for run in range(1, count + 3):
                row = [n, mode, run - 2, *key_edit(work / mode, n, run)]
                print("Rename", *row, flush=True)
                if run > 2:
                    yield row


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
            times[":app:compileReleaseKotlin"], kotlin, times[SHRINK], times.get(INDEX, ""),
            times[VERIFY] if project.name != "plain" else "", max(rss), len(rss)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--sizes", type=int, nargs="+", choices=(10, 50, 100, 1000), default=[50])
    parser.add_argument("--scans", type=int, default=6)
    parser.add_argument("--profiles", type=int, default=3)
    parser.add_argument("--unchanged", type=int, default=0, help="profile unchanged builds with configuration reuse")
    parser.add_argument("--edits", type=int, default=0, help="profile key renames separately")
    parser.add_argument("--offline", action="store_true")
    fixture_options(parser)
    args = parser.parse_args()
    counts = (args.scans, args.profiles, args.edits, args.unchanged)
    if min(counts) < 0 or not any(counts):
        parser.error("Choose a positive number of scans or profiles")
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=False)
    with (out / "scan.csv").open("w", newline="") as scans, \
            (out / "profile.csv").open("w", newline="") as profiles, \
            (out / "unchanged.csv").open("w", newline="") as noops, \
            (out / "rename.csv").open("w", newline="") as edits:
        uw = csv.writer(noops, lineterminator="\n")
        uw.writerow(("n,mode,round,elapsed_ms,total_ms,startup_ms,execution_ms,kotlin_sum_ms,r8_ms,lint_ms,"
                     "generators_sum_ms,index_ms,verify_ms,policy_ms").split(","))
        ew = csv.writer(edits, lineterminator="\n")
        ew.writerow(("n,mode,round,total_ms,configuration_ms,execution_ms,compiled,kotlin_sum_ms,r8_ms,"
                     "index_ms,verify_ms,configuration").split(","))
        sw = csv.writer(scans, lineterminator="\n")
        pw = csv.writer(profiles, lineterminator="\n")
        sw.writerow("n,mode,round,index_action_ms,index_task_ms,verify_action_ms,verify_task_ms,files,classes,external_classes,class_bytes".split(","))
        pw.writerow(("n,mode,round,total_ms,configuration_ms,execution_ms,app_kotlin_ms,library_kotlin_sum_ms,"
                     "r8_ms,index_ms,verify_ms,peak_rss_kib,samples").split(","))
        for n in args.sizes:
            work = out / str(n)
            with isolated(work):
                for mode in MODES if args.profiles or args.edits or args.unchanged else MODES[1:]:
                    project = work / mode
                    prepare(project, mode, n, args)
                    build(project, work / f"prepare-{mode}.log", ["--no-build-cache", "--no-configuration-cache",
                                                                *(["--offline"] if args.offline else []), ASSEMBLE])
                    keys(project, n)
                if args.scans:
                    for run in range(-1, args.scans + 1):
                        for mode in (MODES[1:] if run % 2 else MODES[:0:-1]):
                            row = [n, mode, run, *scan(work / mode, n, run, args.large)]
                            print("Scan", *row, flush=True)
                            if run > 0:
                                sw.writerow(row)
                                scans.flush()
            for row in unchanged(work, n, args.unchanged):
                uw.writerow(row)
                noops.flush()
            for row in renames(work, n, args.edits):
                ew.writerow(row)
                edits.flush()
            # Retire the shared preparation daemon before sampling fresh processes.
            for run in range(1, args.profiles + 1):
                offset = (run - 1) % len(MODES)
                for mode in MODES[offset:] + MODES[:offset]:
                    row = [n, mode, run, *profile(work / mode, n, run)]
                    print("Profile", *row, flush=True)
                    pw.writerow(row)
                    profiles.flush()


if __name__ == "__main__":
    main()
