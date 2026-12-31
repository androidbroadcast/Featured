#!/usr/bin/env python3
"""Measure a 50-module Android release, rotating matched consumers between repetitions."""
import argparse
from contextlib import contextmanager
import csv
import os
from pathlib import Path
import re
import shutil
import subprocess
import time
import zipfile

from fixture import LIBS, MODES, ROOT, options as fixture_options, prepare

GRADLE = [ROOT / "gradlew", "--console=plain", "--no-scan", "--max-workers=4"]
ASSEMBLE = ":app:assembleRelease"
INDEX = ":app:indexFeaturedClasspathRelease"
VERIFY = ":app:verifyFeaturedKeysRelease"
SHRINK = ":app:minifyReleaseWithR8"
COMPILE = ":feature0:compileKotlin"
KOTLIN = [f":feature{i}:compileKotlin" for i in range(LIBS)] + [":app:compileReleaseKotlin"]
GENERATORS = [f":feature{i}:generateConfigParam" for i in range(LIBS)] + [":app:generateConfigParamRelease"]
POLICY = ":app:generateFeaturedPolicyRelease"
KEYS = "app/build/featured/release/keys.txt"
APK = "app/build/outputs/apk/release/app-release.apk"
CASES = ("clean", "noop", "no-cc", "restore", "body", "abi", "key")
HEADER = ("n,case,mode,round,ms,configuration,index,verify,generated,compiled,cached,r8,executed,apk_bytes,dex_bytes,"
          "host_steal_pct,daemon_cpu_ms,daemon_started").split(",")


def registry(work):
    return f"-Dorg.gradle.daemon.registry.base={work / '.daemons'}"


def record_compiler(work, mode, logs):
    # Probe only this batch's daemon, after the last measured build. Other JVMs may lack jcmd.
    tool = shutil.which("jcmd")
    if not tool or len(logs) != 1:
        return
    pid = re.fullmatch(r"daemon-([1-9][0-9]*)[.]out[.]log", next(iter(logs)).name)
    if pid:
        try:
            result = subprocess.run([tool, pid[1], "Compiler.codecache"], text=True, capture_output=True, timeout=15)
        except (OSError, subprocess.TimeoutExpired):
            return
        if result.returncode == 0:
            lines = [line.strip() for line in result.stdout.splitlines()
                     if line.strip().startswith(("CodeHeap ", "CodeCache:", "compilation:", "stopped_count=", "full_count="))]
            (work / f"compiler-{mode}.txt").write_text("\n".join(lines) + "\n")


@contextmanager
def isolated(work, mode=None):
    # Keep the wrapper distribution and artifact caches. The registry belongs to
    # this newly generated directory, so retiring a batch leaves IDE builds alone.
    before = set((work / ".daemons").glob("*/daemon-*.out.log"))
    try:
        yield
        if mode:
            record_compiler(work, mode, set((work / ".daemons").glob("*/daemon-*.out.log")) - before)
    finally:
        if any((work / ".daemons").glob("*/daemon-*.out.log")):
            subprocess.run([*GRADLE, registry(work), "--stop"], cwd=work, check=True, stdout=subprocess.DEVNULL)


def build(project, log, args):
    with log.open("w") as stream:
        start = time.perf_counter_ns()
        cmd = [*GRADLE, registry(project.parent), *args]
        result = subprocess.run(cmd, cwd=project, stdout=stream, stderr=subprocess.STDOUT)
        elapsed = (time.perf_counter_ns() - start) / 1e6
    text = log.read_text()
    if result.returncode or "BUILD SUCCESSFUL" not in text or "Featured IR disabled" in text:
        raise RuntimeError(f"Failed build in {log}\n{text[-1800:]}")
    if not any((project.parent / ".daemons").glob("*/daemon-*.out.log")):
        raise RuntimeError("Gradle did not use the project-specific daemon registry")
    return round(elapsed, 2), text


def edit(project, case, step):
    source = project / "feature0/src/main/kotlin/Feature.kt"
    if case == "body":
        body, hits = re.subn(r"base\(\): Int = \d+", f"base(): Int = {step + 1}", source.read_text())
    elif case == "abi":
        body = re.sub(r"public fun change\d+.*\n", "", source.read_text())
        body += f"public fun change{step}(): Int = {step}\n"
        hits = 1
    elif case == "key":
        if project.name != "plain":
            source = project / "feature0/build.gradle.kts"
        body, hits = re.subn(r'"rule\.0(?:\.edit\d+)?"', f'"rule.0.edit{step}"', source.read_text())
    else:
        return
    if hits != 1 or body == source.read_text():
        raise ValueError(f"Expected a single {case} edit in {source}")
    source.write_text(body)


def sizes(project):
    apk = project / APK
    with zipfile.ZipFile(apk) as archive:
        dex = sum(entry.file_size for entry in archive.infolist() if entry.filename.endswith(".dex"))
    if not dex:
        raise ValueError(f"Empty DEX in {apk}")
    return apk.stat().st_size, dex


def keys(project, n):
    report = project / KEYS
    if project.name == "plain":
        if report.exists():
            raise ValueError("Unexpected baseline verification")
        return set()
    rows = report.read_text().splitlines()
    result = {line.split("=")[0] for line in rows}
    if len(result) != n or len(rows) != n or not {"gate.off", "gate.on", "gate.dynamic", "gate.fallback"} <= result:
        raise ValueError(f"Unexpected keys in {report}")
    return result


def check_output(project, case, step):
    jar = project / "feature0/build/libs/feature0.jar"
    if case == "key":
        name = f"rule.0.edit{step}".encode()
        # A class-file UTF8 constant includes the length. Match edit1 and edit10 separately.
        needle = len(name).to_bytes(2, "big") + name
        with zipfile.ZipFile(jar) as archive:
            if not any(needle in archive.read(path) for path in archive.namelist() if path.endswith(".class")):
                raise ValueError(f"Stale key in {jar}")
    elif case in ("body", "abi"):
        code = subprocess.check_output(["javap", "-c", "-p", "-classpath", jar, "bench.f0.FeatureKt"], text=True)
        if case == "abi":
            if re.findall(r"public static final int change(\d+)\(\)", code) != [str(step)]:
                raise ValueError(f"Stale ABI in {jar}")
        else:
            _, method, tail = code.partition("private static final int base();")
            body, end, _ = tail.partition("ireturn")
            if not method or not end or not re.search(rf"(?:iconst_|[bs]ipush\s+|// int ){step + 1}\b", body):
                raise ValueError(f"Stale function body in {jar}")


def task_outcomes(text):
    return {p: status or "ran" for p, status in re.findall(r"^> Task (:[^\s]+)(?: ([^\n]*))?$", text, re.M)}


def validate_tasks(tasks, case, featured, record, log):
    expected = [ASSEMBLE, SHRINK, *KOTLIN]
    if featured:
        expected += [INDEX, VERIFY, POLICY, *GENERATORS]
    for task in expected:
        if task not in tasks:
            raise ValueError(f"Missing {task} in {log}")

    def check(task, status):
        if tasks[task] != status:
            raise ValueError(f"Expected {task} {status}, got {tasks[task]} in {log}")

    if case in ("body", "abi", "key", "clean"):
        check(SHRINK, "ran")
        affected = {COMPILE}
        if case == "abi" or (case == "key" and featured):
            # The app and libraries whose dependencies include feature0 see a new ABI.
            # A handwritten key, unlike the generated descriptor, is a private body edit.
            affected.add(":app:compileReleaseKotlin")
            affected.update(KOTLIN[i] for i in range(10, LIBS) if i % 10 in (0, 9))
        for task in KOTLIN:
            check(task, "ran" if case == "clean" or task in affected else "UP-TO-DATE")
        if featured:
            check(INDEX, "ran")
            for task in (VERIFY, POLICY):
                check(task, "UP-TO-DATE" if case in ("body", "abi") else "ran")
            for task in GENERATORS:
                changed = case == "clean" or (case == "key" and task == ":feature0:generateConfigParam")
                check(task, "ran" if changed else "UP-TO-DATE")
    if record and case in ("noop", "no-cc", "restore"):
        for task in expected[1:]:
            check(task, "FROM-CACHE" if case == "restore" else "UP-TO-DATE")


def host_cpu(path=Path("/proc/stat")):
    # Each Linux CPU counter is cumulative. Guest time is already counted in user and nice.
    try:
        with path.open() as stream:
            fields = stream.readline().split()
        if len(fields) >= 9 and fields[0] == "cpu":
            return sum(map(int, fields[1:9])), int(fields[8])
    except (OSError, ValueError):
        pass
    return None


def steal_percent(start, end):
    if start is None or end is None:
        return ""
    elapsed, stolen = end[0] - start[0], end[1] - start[1]
    return round(100 * stolen / elapsed, 2) if elapsed > 0 and 0 <= stolen <= elapsed else ""


def daemon_cpu(work, proc=Path("/proc")):
    # Each registry is private to this experiment. Use the latest log after a warmup.
    try:
        log = max((work / ".daemons").glob("*/daemon-*.out.log"), key=lambda f: f.stat().st_mtime_ns)
        pid = re.fullmatch(r"daemon-([1-9][0-9]*)[.]out[.]log", log.name)
        if pid:
            # In /proc/PID/stat the process name may contain whitespace and parentheses.
            # Fields 14, 15 and 22 are user CPU, system CPU and the process start tick.
            fields = (proc / pid[1] / "stat").read_bytes().rpartition(b")")[2].split()
            if fields[0] != b"Z":
                return (pid[1], int(fields[19])), int(fields[11]) + int(fields[12])
    except (OSError, ValueError, IndexError):
        pass
    return None


def daemon_cpu_ms(start, end):
    if start is None or end is None or start[0] != end[0] or end[1] < start[1]:
        return ""
    return round(1000 * (end[1] - start[1]) / os.sysconf("SC_CLK_TCK"), 2)


def configuration(text, case, featured, record, log):
    reused = "Reusing configuration cache" in text
    stored = "Configuration cache entry stored" in text
    if case == "no-cc":
        if reused or stored:
            raise ValueError(f"Unexpected configuration cache in {log}")
        return "off"
    if reused == stored:
        raise ValueError(f"Expected one configuration cache outcome in {log}")
    # Renaming a handwritten lookup changes only a method body. A DSL edit changes the build script.
    if record and stored != (case == "key" and featured):
        raise ValueError(f"Unexpected configuration in {log}")
    return "reused" if reused else "stored"


def sample(project, n, case, step, record):
    edit(project, case, step)
    args = ["--offline", "--build-cache" if case == "restore" else "--no-build-cache",
            "--no-configuration-cache" if case == "no-cc" else "--configuration-cache"]
    if case in ("clean", "restore"):
        args.append("clean")
    args.append(ASSEMBLE)
    log = project.parent / f"{case}-{step}-{project.name}.log"
    daemon = daemon_cpu(project.parent)
    cpu = host_cpu()
    elapsed, text = build(project, log, args)
    stolen = steal_percent(cpu, host_cpu())
    used = daemon_cpu_ms(daemon, daemon_cpu(project.parent))
    index = keys(project, n)
    if case == "key" and index and f"rule.0.edit{step}" not in index:
        raise ValueError(f"Stale verification in {log}")
    tasks = task_outcomes(text)
    ran = [p for p, status in tasks.items() if status == "ran"]
    config = configuration(text, case, bool(index), record, log)
    validate_tasks(tasks, case, bool(index), record, log)
    check_output(project, case, step)
    return [elapsed, config, tasks.get(INDEX, "-"), tasks.get(VERIFY, "-"),
            sum(":generateConfigParam" in p for p in ran),
            sum(p.endswith((":compileKotlin", ":compileReleaseKotlin")) for p in ran),
            list(tasks.values()).count("FROM-CACHE"), tasks[SHRINK],
            len(ran), *sizes(project), stolen, used, int("Starting a Gradle Daemon" in text)]


def schedule(case, count, order, modes):
    if order == "blocked":
        # A developer iterating on one project leaves it warm in the daemon.
        # Rotate which mode starts each case to spread host drift across modes.
        start = CASES.index(case) % len(modes)
        for mode in modes[start:] + modes[:start]:
            for i in range(count):
                yield i, mode
    else:
        for i in range(count):
            start = i % len(modes)
            for mode in modes[start:] + modes[:start]:
                yield i, mode


def batches(case, args, modes):
    count = args.warmups + args.runs
    if args.order != "isolated":
        yield 0, schedule(case, count, args.order, modes)
        return
    # One fresh daemon per mode, never three resident daemons. Repeat with
    # each mode in every position to separate classpath changes from host drift.
    for block in range(len(modes)):
        start = (CASES.index(case) + block) % len(modes)
        for mode in modes[start:] + modes[:start]:
            yield block, schedule(case, count, "blocked", (mode,))


def sessions(modes):
    # Each project starts once in each position. The daemon stays with this project
    # for the whole edit sequence. No classpath switches between measured builds.
    for block in range(len(modes)):
        for mode in modes[block:] + modes[:block]:
            yield block, mode


def series(args, n, writer, stream):
    work = args.out / str(n)
    modes = MODES[1:] if args.ir_pair else MODES

    def prime(project):
        mode = project.name
        prepare(project, mode, n, args)
        print(f"Preparing {project}", flush=True)
        build(project, project.parent / f"prepare-{mode}.log",
              ["--no-build-cache", "--configuration-cache", *(["--offline"] if args.offline else []), ASSEMBLE])
        keys(project, n)

    def measure(project, case, block, i):
        mode = project.name
        run = i + 1 - args.warmups
        step = (0 if args.order == "session" else block) * (args.warmups + args.runs) + i + 1
        result = sample(project, n, case, step, run > 0)
        print(n, case, mode, block, run, *result[:6], flush=True)
        if run > 0:
            if result[-1]:
                raise RuntimeError(f"Daemon restarted during {case} {mode} round {run}")
            writer.writerow([n, case, mode, block * args.runs + run, *result])
            stream.flush()

    if args.order == "session":
        for block, mode in sessions(modes):
            directory = work / str(block)
            with isolated(directory, mode):
                prime(directory / mode)
                for case in args.cases:
                    for i in range(args.warmups + args.runs):
                        measure(directory / mode, case, block, i)
        return
    with isolated(work):
        for mode in modes:
            prime(work / mode)
    for case in args.cases:
        for block, batch in batches(case, args, modes):
            # A rotating batch shares one daemon across projects. Inspect it only
            # after all of the case's observations have been recorded.
            with isolated(work, case if args.order == "rotating" else None):
                for i, mode in batch:
                    measure(work / mode, case, block, i)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True, help="new directory outside the checkout")
    parser.add_argument("--sizes", type=int, nargs="+", choices=(10, 50, 100, 1000), default=[50])
    parser.add_argument("--cases", choices=CASES, nargs="+", default=CASES)
    parser.add_argument("--warmups", type=int, default=2)
    parser.add_argument("--runs", type=int, default=6)
    parser.add_argument("--order", choices=("rotating", "blocked", "isolated", "session"), default="rotating",
                        help="isolated starts a daemon per case and mode, session keeps one per project for all cases")
    parser.add_argument("--ir-pair", action="store_true", help="compare only the two Featured consumers")
    parser.add_argument("--offline", action="store_true", help="also use the local cache during preparation")
    fixture_options(parser)
    args = parser.parse_args()
    if min(args.runs, args.warmups) < 1:
        parser.error("Use at least one warmup and one measurement")
    if len(set(args.sizes)) != len(args.sizes) or len(set(args.cases)) != len(args.cases):
        parser.error("Use unique sizes and cases")
    args.out = args.out.resolve()
    args.out.mkdir(parents=True, exist_ok=False)
    with (args.out / "builds.csv").open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(HEADER)
        for n in args.sizes:
            series(args, n, writer, stream)


if __name__ == "__main__":
    main()
