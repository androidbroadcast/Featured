#!/usr/bin/env python3
"""Summarize paired Gradle executions. Reject missing modes or duplicate rounds."""
import argparse
from collections import defaultdict
import csv
from decimal import Decimal
import math
from pathlib import Path
from statistics import median
import sys

from builds import CASES, sessions
from fixture import MODES


# 2.0.0-rc01. Compare each mode to the handwritten project from the same series.
BUDGET = {"clean": 20, "noop": 30, "no-cc": 30, "restore": 30, "body": 25, "abi": 25, "key": 70}


def check_budget(groups, sequence):
    if set(groups) != {(50, case) for case in CASES}:
        raise ValueError("The RC budget requires all seven cases at 50 flags")
    # Diagnostic orders can have exactly the same number of observations. They
    # switch projects in the same daemon and do not match the baseline schedule.
    expected = [(mode, case, block * 4 + run) for block, mode in sessions(MODES)
                for case in CASES for run in range(1, 5)]
    if sequence != expected:
        raise ValueError("The RC budget requires the original CSV from --order session --runs 4")
    failed = []
    for case in CASES:
        rounds = groups[50, case]
        if len(rounds) != 12 or any(row["daemon_started"] != "0" for g in rounds.values() for row in g.values()):
            raise ValueError(f"{case}: expected 12 complete rounds without daemon restarts")
        times = {m: median(Decimal(g[m]["ms"]) for g in rounds.values()) for m in MODES}
        limit = BUDGET[case]
        ceiling = times["plain"] * (100 + limit) / 100
        for mode in MODES[1:]:
            passed = times[mode] <= ceiling
            if not passed:
                failed.append(f"{case}/{mode}")
            print(f"{'PASS' if passed else 'FAIL'} {case}/{mode} {times[mode]} ms, "
                  f"limit {ceiling} ms (+{limit}% over {times['plain']} ms)", file=sys.stderr)
    if failed:
        raise SystemExit("Outside the RC build budget: " + ", ".join(failed))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    parser.add_argument("--ir-pair", action="store_true", help="expect just the two Featured consumers")
    parser.add_argument("--check-budget", action="store_true", help="enforce the 2.0.0-rc01 session budget")
    args = parser.parse_args()
    if args.check_budget and (args.ir_pair or len(args.files) != 1):
        parser.error("Use a single three-mode series to check the RC budget")
    modes = MODES[1:] if args.ir_pair else MODES
    groups = defaultdict(lambda: defaultdict(dict))
    sequence = []
    for path in args.files:
        with path.open() as stream:
            for row in csv.DictReader(stream):
                group = groups[int(row["n"]), row["case"]][int(row["round"])]
                mode = row["mode"]
                if mode in group or mode not in MODES or not 0 < float(row["ms"]) < math.inf:
                    raise ValueError(f"Bad or repeated row in {path}: {row}")
                group[mode] = row
                if args.check_budget:
                    sequence.append((mode, row["case"], int(row["round"])))
    if not groups:
        raise ValueError("No complete rounds")
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(("n,case,mode,runs,min_ms,median_ms,max_ms,paired_delta_plain_ms,paired_delta_no_ir_ms,"
                     "configuration,index,verify,generated,compiled,cached,r8,daemon_starts,paired_delta_plain_pct,"
                     "paired_delta_no_ir_pct,median_delta_plain_pct,median_delta_no_ir_pct").split(","))
    for (n, case), rounds in sorted(groups.items(), key=lambda t: (t[0][0], CASES.index(t[0][1]))):
        if sorted(rounds) != list(range(1, len(rounds) + 1)) or any(set(g) != set(modes) for g in rounds.values()):
            raise ValueError(f"Incomplete rounds for {n} {case}")
        for mode in modes:
            samples = [g[mode] for g in rounds.values()]
            times = [float(s["ms"]) for s in samples]

            def relative_to(other):
                return round(median(float(g[mode]["ms"]) - float(g[other]["ms"]) for g in rounds.values()), 2)

            def percent(other):
                return round(median(100 * (float(g[mode]["ms"]) / float(g[other]["ms"]) - 1)
                                    for g in rounds.values()), 2)

            def median_percent(other):
                baseline = median(float(g[other]["ms"]) for g in rounds.values())
                return round(100 * (median(times) / baseline - 1), 2)

            statuses = ["|".join(sorted({s.get(k, "-") for s in samples}))
                        for k in ("configuration", "index", "verify", "generated", "compiled", "cached", "r8")]
            writer.writerow([n, case, mode, len(times), min(times), round(median(times), 2), max(times),
                             "" if args.ir_pair else relative_to("plain"), relative_to("no-ir") if mode == "ir" else "",
                             *statuses, sum(int(s["daemon_started"]) for s in samples),
                             "" if args.ir_pair else percent("plain"), percent("no-ir") if mode == "ir" else "",
                             "" if args.ir_pair else median_percent("plain"),
                             median_percent("no-ir") if mode == "ir" else ""])
    if args.check_budget:
        check_budget(groups, sequence)


if __name__ == "__main__":
    main()
