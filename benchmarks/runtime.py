#!/usr/bin/env python3
"""Stage a standalone published consumer. Build all sizes before timing any process."""
import argparse
import collections
from contextlib import ExitStack
import csv
import hashlib
import os
from pathlib import Path
import random
import shlex
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
APP = "dev.androidbroadcast.featured.benchmark"
METRICS = (
    "rawInt rawMapInt remoteInt snapshotInt local missing invalidInt forced getter groupInt inspect "
    "remoteBoolean remoteString remoteLong remoteDouble createClose snapshot groupSnapshot copyMap "
    "create rawMapCopy publishMap overrideRead setReset observeFirst rawFan1 observeFan1 rawFanN observeFanN lastFieldUpdate"
).split()
ONCE = "firstCreate firstGetter heapBaseline heapOpen heapBeforeCopies heapWithCopies".split()
TRACE = "getter snapshotGetter counter sample1in100 snapshotCounter snapshotSample1in100".split()
COLUMNS = "platform,fork,n,op,round,count,ns,allocated,checksum,heap,pss_kb".split(",")


def stage(work, n, platforms, offline, core_repo=None, trace_repo=None):
    project = work / str(n)
    shutil.copytree(ROOT / "benchmarks/runtime", project, ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin"))
    (project / "gradle").mkdir()
    shutil.copy2(ROOT / "gradle/libs.versions.toml", project / "gradle")
    if trace_repo:
        # Stage a separate QA workload. Keep the published alpha01 baseline untouched.
        source = project / "model/src/commonMain/kotlin/bench"
        shutil.copy2(ROOT / "benchmarks/tracing/ReadWorkload.kt", source / "RuntimeBench.kt")
        shutil.copy2(ROOT / "benchmarks/tracing/model/ReadTrace.kt", source)
        settings = project / "settings.gradle.kts"
        local = """
        exclusiveContent {
            forRepository { maven { url = uri("%s") } }
            filter { includeGroupAndSubgroups("dev.androidbroadcast.featured") }
        }""" % trace_repo.resolve().as_uri()
        settings.write_text(settings.read_text().replace("repositories {", "repositories {" + local))
    if core_repo:
        # Generate a second, isolated project. Only the core coordinates change
        # repository. The published plugin, overrides and transitive graph stay fixed.
        settings = project / "settings.gradle.kts"
        marker = "dependencyResolutionManagement {\n    repositories {"
        if settings.read_text().count(marker) != 1:
            raise RuntimeError("Missing dependency repositories")
        local = """
        exclusiveContent {
            forRepository { maven { url = uri("%s") } }
            filter { includeModuleByRegex("dev[.]androidbroadcast[.]featured", "featured-core(-.*)?") }
        }""" % core_repo.resolve().as_uri()
        settings.write_text(settings.read_text().replace(marker, marker + local))
    # Keep the lookup typed and vary keys without using internal factories or reflection.
    params = ", ".join(["Flags.number"] + [f"Flags.item{i}" for i in range(9, n)])
    source = project / "model/src/commonMain/kotlin/bench/Input.kt"
    source.write_text(f"package bench\ninternal const val FLAG_COUNT = {n}\ninternal fun rotatingParams() = arrayOf({params})\n")
    tasks = []
    if "jvm" in platforms:
        tasks.append(":model:installJvm")
    if "android" in platforms:
        tasks.append(":app:assembleRelease")
    command = [ROOT / "gradlew", "--console=plain", "--no-scan", "--max-workers=4", f"-Pflags={n}", *tasks]
    if trace_repo:
        version, = [line.split("=", 1)[1] for line in (ROOT / "gradle.properties").read_text().splitlines()
                    if line.startswith("VERSION_NAME=")]
        command.append(f"-PfeaturedVersion={version}")
    if offline:
        command.append("--offline")
    print("Build", project, flush=True)
    with (work / f"build-{n}.log").open("w") as log:
        subprocess.run(command, cwd=project, stdout=log, stderr=subprocess.STDOUT, check=True)
    if core_repo and "jvm" in platforms:
        jars = [f for f in (project / "model/build/runtime").glob("*.jar")
                if f.name.startswith(("core-jvm", "featured-core-jvm"))]
        artifacts = core_repo / "dev/androidbroadcast/featured/featured-core-jvm"
        if len(jars) != 1 or not any(f.read_bytes() == jars[0].read_bytes() for f in artifacts.glob("*/*.jar")):
            raise RuntimeError(f"Staged core JAR does not match the candidate in {core_repo}")
        print("Candidate core SHA-256", hashlib.sha256(jars[0].read_bytes()).hexdigest(), flush=True)


def run(project, out, n, platform, fork, adb):
    if platform == "jvm":
        cmd = [Path(os.environ["JAVA_HOME"]) / "bin/java", "-Xbatch", "-XX:-TieredCompilation",
               "-XX:CompileThreshold=1500", "-Xms256m", "-Xmx256m", "-cp", project / "model/build/runtime/*", "bench.MainKt"]
    else:
        apk = project / "app/build/outputs/apk/release/app-release.apk"
        subprocess.run([*adb, "install", "-r", "-t", apk], check=True, timeout=120)
        compiled = subprocess.check_output([*adb, "shell", "cmd", "package", "compile",
                                            "-f", "-m", "speed", APP], text=True, timeout=120)
        if "Success" not in compiled:
            raise RuntimeError(compiled)
        cmd = [*adb, "shell", "am", "instrument", "-w", "-r", f"{APP}/bench.Probe"]
    result = subprocess.run(cmd, capture_output=True, text=True, timeout=300)
    (out / f"{platform}-{n}-{fork}.txt").write_text(result.stdout + result.stderr)
    result.check_returncode()
    if platform == "android" and "INSTRUMENTATION_CODE: -1" not in result.stdout:
        raise RuntimeError(result.stdout[-1500:])
    rows = [line[4:].split(",") for line in result.stdout.splitlines() if line.startswith("ROW:")]
    tracing = (project / "model/src/commonMain/kotlin/bench/ReadTrace.kt").exists()
    expected = collections.Counter({op: 7 for op in TRACE} if tracing else
                                   {op: 7 for op in METRICS} | {op: 1 for op in ONCE})
    actual = collections.Counter(row[1] for row in rows)
    if actual != expected or any(len(row) != 9 or int(row[0]) != n for row in rows):
        raise RuntimeError(f"Incomplete run {platform} {n} {fork}: {expected - actual} missing, {actual - expected} extra")
    return [[platform, fork, *row] for row in rows]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True, help="new directory outside the checkout")
    parser.add_argument("--platform", choices=["jvm", "android", "both"], default="jvm")
    parser.add_argument("--sizes", type=int, nargs="+", choices=[10, 50, 100, 1000], default=[10, 50, 100, 1000])
    parser.add_argument("--forks", type=int, default=3)
    parser.add_argument("--device", help="explicit Android serial")
    parser.add_argument("--transport", default="simlock adb")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--built", type=Path, help="reuse a previous build directory")
    parser.add_argument("--compare-core", type=Path, help="also stage and alternate the core from this isolated Maven repo")
    parser.add_argument("--trace-repo", type=Path, help="build the QA read tracing experiment from this isolated candidate repository")
    parser.add_argument("--build-only", action="store_true")
    args = parser.parse_args()
    platforms = ["jvm", "android"] if args.platform == "both" else [args.platform]
    if "android" in platforms and not args.device and not args.build_only:
        parser.error("--device is required for Android")
    if args.forks < 1 or len(set(args.sizes)) != len(args.sizes):
        parser.error("Use positive forks and unique sizes")
    if args.compare_core and (not args.compare_core.is_dir() or args.build_only):
        parser.error("--compare-core requires a local repository and a measurement run")
    if args.trace_repo and (not args.trace_repo.is_dir() or args.compare_core or args.built):
        parser.error("--trace-repo requires a local repository and a fresh standalone build")
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=False)
    work = args.built.resolve() if args.built else out / "projects"
    if not args.built:
        for n in args.sizes:
            stage(work, n, platforms, args.offline, trace_repo=args.trace_repo)
    if args.build_only:
        return
    projects = {"": work}
    if args.compare_core:
        projects["-candidate"] = out / "candidate"
        for n in args.sizes:
            stage(projects["-candidate"], n, platforms, args.offline, args.compare_core)
    adb = shlex.split(args.transport) + ["-s", args.device]
    for platform in platforms:
        with ExitStack() as stack:
            outputs = {}
            for suffix in projects:
                stream = stack.enter_context((out / f"{platform}{suffix}.csv").open("w", newline=""))
                writer = csv.writer(stream, lineterminator="\n")
                writer.writerow(COLUMNS)
                outputs[suffix] = stream, writer
            for fork in range(1, args.forks + 1):
                order = args.sizes.copy()
                random.Random(fork).shuffle(order)
                for n in order:
                    for suffix in (projects if fork % 2 else reversed(projects)):
                        print(f"{platform}{suffix} {fork=} {n=}", flush=True)
                        project = projects[suffix] / str(n)
                        stream, writer = outputs[suffix]
                        writer.writerows(run(project, out / ("candidate" if suffix else "."), n, platform, fork, adb))
                        stream.flush()


if __name__ == "__main__":
    main()
