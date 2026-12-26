#!/usr/bin/env python3
"""Compare daemon class retention across repeated builds of one or more consumers."""
import argparse
import csv
from pathlib import Path
import re
import subprocess
import zipfile

from builds import ASSEMBLE, build, edit, isolated, keys, sizes
from fixture import MODES, prepare

PROJECTS = {**{mode: mode for mode in MODES}, "plain-2": "plain", "plain-3": "plain", "ir-2": "ir",
            "alternate-1": "plain", "alternate-2": "plain"}
SERIES = {
    **{mode: (mode,) for mode in MODES},
    "plain-copies": ("plain", "plain-2", "plain-3"),
    "featured-copies": ("ir", "no-ir", "ir-2"),
    "rotating": MODES,
    "plain-classpaths": ("plain", "alternate-1", "alternate-2"),
}


def change_classpath(project):
    # A resource-only JAR changes the buildscript classpath identity. It contains
    # no executable code, applies no plugin and never enters the app dependencies.
    resource = project.parent / "resource-only.jar"
    if not resource.exists():
        with zipfile.ZipFile(resource, "x") as jar:
            jar.writestr(zipfile.ZipInfo("probe.txt"), b"classpath control")
    root = project / "build.gradle.kts"
    marker = 'buildscript { dependencies { classpath(files("../resource-only.jar")) } }\n'
    root.write_text(marker + root.read_text())


def memory(work, pid, collect):
    # Only attach to the daemon created in this experiment's private registry.
    if not any((work / ".daemons").glob(f"*/daemon-{pid}.out.log")):
        raise ValueError(f"Unrecognized Gradle daemon {pid}")

    def jcmd(command):
        return subprocess.check_output(["jcmd", pid, command], text=True, timeout=90)

    if collect and "Command executed successfully" not in jcmd("GC.run"):
        raise RuntimeError("Explicit collection failed")
    heap = jcmd("GC.heap_info")
    meta = re.search(r"Metaspace\s+used (\d+)K", heap)
    space = re.search(r"class space\s+used (\d+)K, committed \d+K, reserved (\d+)K", heap)
    loaders = re.search(r"Total = (\d+)\s+(\d+)", jcmd("VM.classloader_stats"))
    if not (meta and space and loaders):
        raise RuntimeError(f"Unexpected JDK 17 counters: {heap}")
    return [int(meta[1]), int(space[1]), int(space[2]), int(loaders[1]), int(loaders[2])]


def repeat(work, case, count, writer, stream):
    pid = None
    order = SERIES[case]
    for i in range(count + 3):
        # Three warmup edits, then the same number of private edits in every series.
        name = order[i % len(order)]
        project = work / name
        log = work / f"{case}-{i}-{name}.log"
        edit(project, "body", (count + 3) * list(SERIES).index(case) + i + 1)
        _, text = build(project, log, ["--info", "--offline", "--configuration-cache", "--no-build-cache", ASSEMBLE])
        if PROJECTS[name] != "plain":
            keys(project, 50)
        current = re.search(r"logging from the daemon \(pid: (\d+)\)", text)
        if not current or (pid and current[1] != pid) or "Reusing configuration cache" not in text:
            raise RuntimeError(f"Changed daemon or configuration in {log}")
        pid = current[1]
        completed = i - 2
        if completed in (0, count // 2, count):
            for collect in (False, True):
                row = [case, completed, int(collect), *memory(work, pid, collect)]
                writer.writerow(row)
                stream.flush()
                print(*row, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--edits", type=int, default=12)
    parser.add_argument("--series", choices=SERIES.keys(), nargs="+", default=list(SERIES))
    args = parser.parse_args()
    if args.edits < 6 or args.edits % 6:
        parser.error("Use a positive multiple of six edits")
    work = args.out.resolve()
    work.mkdir(parents=True, exist_ok=False)
    needed = {name for case in args.series for name in SERIES[case]}
    with isolated(work):
        for name, mode in PROJECTS.items():
            if name not in needed:
                continue
            project = work / name
            prepare(project, mode, 50)
            if name.startswith("alternate-"):
                change_classpath(project)
            build(project, work / f"prepare-{name}.log",
                  ["--configuration-cache", "--no-build-cache", *(["--offline"] if args.offline else []), ASSEMBLE])
            if mode == "plain" and sizes(project) != sizes(work / "plain"):
                raise ValueError(f"Different baseline artifact sizes in {name}")
    with (work / "retention.csv").open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("case,edits,after_gc,metaspace_kib,class_space_kib,reserved_class_kib,loaders,classes".split(","))
        for case in args.series:
            with isolated(work):
                repeat(work, case, args.edits, writer, stream)


if __name__ == "__main__":
    main()
