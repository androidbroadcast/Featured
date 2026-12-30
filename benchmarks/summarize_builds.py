#!/usr/bin/env python3
"""Summarize paired Gradle executions. Reject missing modes or duplicate rounds."""
import argparse
from collections import defaultdict
import csv
import math
from pathlib import Path
from statistics import median
import sys

from builds import CASES
from fixture import MODES


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    parser.add_argument("--ir-pair", action="store_true", help="expect just the two Featured consumers")
    args = parser.parse_args()
    modes = MODES[1:] if args.ir_pair else MODES
    groups = defaultdict(lambda: defaultdict(dict))
    for path in args.files:
        with path.open() as stream:
            for row in csv.DictReader(stream):
                group = groups[int(row["n"]), row["case"]][int(row["round"])]
                mode = row["mode"]
                if mode in group or mode not in MODES or not 0 < float(row["ms"]) < math.inf:
                    raise ValueError(f"Bad or repeated row in {path}: {row}")
                group[mode] = row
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


if __name__ == "__main__":
    main()
