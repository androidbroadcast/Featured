#!/usr/bin/env python3
"""Launch the matched R8 fixtures on an explicitly selected Android test device."""
import argparse
import csv
from pathlib import Path
import re
import shlex
import subprocess

from fixture import LIBS, MODES
from proof import ALWAYS, DYNAMIC, GUARDED

PACKAGE = "bench.app.buildprobe"
ACTIVITY = f"{PACKAGE}/bench.app.MainActivity"


def launch(adb, apk, n, live, log):
    def shell(*args):
        return subprocess.check_output([*adb, "shell", *args], text=True, timeout=90)

    start = shell("am", "start", "-S", "-W", "-n", ACTIVITY,
                  "--es", "live", str(live).lower(), "--es", "number", "999")
    pid = shell("pidof", "-s", PACKAGE).strip()
    if "Status: ok" not in start or "LaunchState: COLD" not in start or not pid.isdigit():
        raise RuntimeError(f"Expected a cold start of {ACTIVITY}: {start}")
    mem = shell("dumpsys", "meminfo", "-s", pid)
    lines = shell("logcat", "-d", "--pid=" + pid, "-s", "FeaturedProof:I")
    log.write_text(start + mem + lines)
    # 49 private base() calls and all defaults except rule.0, now set to 999.
    expected = LIBS + (n - 4) * (n - 3) // 2 + 998
    score = re.findall(r"score=(\d+)", lines)
    markers = set(re.findall(r"PROBE_[A-Z]+_\d+", lines))
    expected_markers = {ALWAYS}
    if live:
        expected_markers.add(DYNAMIC)
    if apk.stem in ("enabled", "unguarded"):
        expected_markers.add(GUARDED)
    if score != [str(expected)] or markers != expected_markers:
        raise ValueError(f"Unexpected score or branches for {log}: {score}, {markers}")
    ms = re.search(r"TotalTime:\s*(\d+)", start)
    pss = re.search(r"TOTAL PSS:\s*(\d+)", mem)
    if not ms or not pss:
        raise ValueError(f"Missing launch or PSS measurement in {log}")
    return [int(ms[1]), int(pss[1]), expected, *(int(k in markers) for k in (GUARDED, ALWAYS, DYNAMIC))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proof", type=Path, required=True, help="directory produced by proof.py")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--device", required=True, help="explicit Android serial")
    parser.add_argument("--transport", default="simlock adb")
    parser.add_argument("--sizes", type=int, nargs="+", choices=(10, 50, 100, 1000), default=[50])
    parser.add_argument("--runs", type=int, default=3)
    args = parser.parse_args()
    if args.runs < 1:
        parser.error("Use a positive number of rounds")
    adb = shlex.split(args.transport) + ["-s", args.device]
    args.out.mkdir(parents=True, exist_ok=False)
    with (args.out / "device.csv").open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("n,case,round,live,launch_ms,pss_kib,score,guarded,always,dynamic".split(","))
        for n in args.sizes:
            for run in range(1, args.runs + 1):
                offset = (run - 1) % len(MODES)
                modes = MODES[offset:] + MODES[:offset]
                if run == 1:
                    modes += ("enabled", "unguarded")
                for mode in modes:
                    apk = args.proof / str(n) / f"{mode}.apk"
                    subprocess.run([*adb, "install", "-r", "-t", apk], check=True, timeout=120)
                    result = subprocess.check_output([*adb, "shell", "cmd", "package", "compile",
                                                      "-f", "-m", "speed", PACKAGE], text=True, timeout=120)
                    if "Success" not in result:
                        raise RuntimeError(result)
                    for live in (run % 2 == 1, run % 2 == 0):
                        log = args.out / f"{n}-{mode}-{run}-{int(live)}.log"
                        row = [n, mode, run, int(live), *launch(adb, apk, n, live, log)]
                        print(*row, flush=True)
                        writer.writerow(row)
                        stream.flush()


if __name__ == "__main__":
    main()
