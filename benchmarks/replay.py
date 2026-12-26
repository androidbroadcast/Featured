#!/usr/bin/env python3
"""Replay the supplied alpha01 microbenchmark with JDK 21, without changing its input directory."""
import argparse
import csv
from pathlib import Path
import subprocess

VERSION = "2.0.0-alpha01"
KOTLIN = "2.4.21"


def fetch(out, path, version):
    name = path.split("/")[-1]
    target = out / (name + ".jar")
    subprocess.run(["curl", "-fsSL", "--retry", "2", f"https://repo.maven.apache.org/maven2/{path}/{version}/"
                    f"{name}-{version}.jar", "-o", target], check=True)
    return target.name


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--source", type=Path, default=Path(__file__).parent / "replay/Perf.kt")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=False)
    compiler = args.out / "compiler"
    compiler.mkdir()
    for module in ["stdlib", "script-runtime", "reflect", "compiler-embeddable", "daemon-embeddable"]:
        fetch(compiler, f"org/jetbrains/kotlin/kotlin-{module}", KOTLIN)
    fetch(compiler, "org/jetbrains/annotations", "24.1.0")
    coroutines = fetch(args.out, "org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm", "1.11.0")
    stdlib = fetch(args.out, "org/jetbrains/kotlin/kotlin-stdlib", "2.3.0")
    core = fetch(args.out, "dev/androidbroadcast/featured/featured-core-jvm", VERSION)
    libs = f"{core}:{stdlib}:{coroutines}"
    subprocess.run(["java", "-cp", f"compiler/*:{coroutines}", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                    "-no-stdlib", "-no-reflect", "-jvm-target", "17", "-cp", libs, "-d", "bench.jar",
                    args.source.resolve()], cwd=args.out, check=True)
    with (args.out / "replay.csv").open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("fork,n,op,round,count,ns_per_op,bytes_per_op,checksum".split(","))
        for fork in range(1, 4):
            result = subprocess.run(["java", f"-Dseed={fork}", "-Xbatch", "-XX:-TieredCompilation",
                                     "-Xms256m", "-Xmx256m", "-cp", f"bench.jar:{libs}", "PerfKt"],
                                    cwd=args.out, text=True, capture_output=True, check=True)
            print(result.stderr.strip())
            rows = list(csv.DictReader(result.stdout.splitlines()))
            if len(rows) != 252:
                raise RuntimeError("Missing warmup or measurement rows")
            for row in rows[84:]:
                count = int(row["count"])
                read = row["op"] in {"local", "remoteInt", "snapshotInt"}
                expected = count * (1999 + int(row["n"])) // 2 if read else count
                if int(row["checksum"]) != expected:
                    raise RuntimeError(f"Bad checksum {row}")
                writer.writerow([fork, *row.values()])


if __name__ == "__main__":
    main()
