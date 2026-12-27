#!/usr/bin/env python3
"""Print per-operation time distributions and memory estimates from runtime.py or replay.py output."""
import argparse
from collections import defaultdict
import csv
from pathlib import Path
from statistics import median, quantiles
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    parser.add_argument("--paired", action="store_true", help="compare two generated runs by matched process number")
    args = parser.parse_args()
    writer = csv.writer(sys.stdout, lineterminator="\n")
    if args.paired:
        if len(args.files) != 2:
            parser.error("Pass the baseline CSV and its corresponding candidate CSV")
        paired(*args.files, writer)
        return
    writer.writerow("platform,n,op,unit,samples,min,median,p90,max,allocated_bytes_per_op".split(","))
    for source in args.files:
        with source.open() as stream:
            summarize(csv.DictReader(stream), writer)


def paired(before, after, writer):
    pairs = defaultdict(lambda: defaultdict(list))
    with before.open() as a, after.open() as b:
        seen = set()
        for lhs, rhs in zip(csv.DictReader(a), csv.DictReader(b), strict=True):
            key = lhs["platform"], int(lhs["n"]), lhs["op"]
            identity = key, lhs["fork"], lhs["round"]
            fields = ("platform", "n", "op", "fork", "round", "count", "checksum")
            if identity in seen or any(lhs[k] != rhs[k] for k in fields):
                raise ValueError(f"Unmatched rows for {identity}")
            seen.add(identity)
            if not lhs["heap"]:
                pairs[key][lhs["fork"]].append([int(r["ns"]) / int(r["count"]) for r in (lhs, rhs)])
    writer.writerow("platform,n,op,pairs,published_ns,candidate_ns,min_delta_ns,median_delta_ns,max_delta_ns".split(","))
    for key, forks in sorted(pairs.items()):
        by_fork = []
        for samples in forks.values():
            x, y = zip(*samples)
            by_fork.append((median(x), median(y)))
        left, right = zip(*by_fork)
        delta = [y - x for x, y in by_fork]
        values = median(left), median(right), min(delta), median(delta), max(delta)
        writer.writerow([*key, len(forks), *(round(v, 2) for v in values)])


def summarize(rows, writer):
    times = defaultdict(list)
    allocations = defaultdict(lambda: defaultdict(list))
    memory = defaultdict(dict)
    seen = set()
    for row in rows:
        mode = row.get("platform", "replay")
        n, op, fork, count = int(row["n"]), row["op"], int(row["fork"]), int(row["count"])
        key = (mode, n, op, "ns")
        sample = key, fork, row["round"]
        if sample in seen or count <= 0:
            raise ValueError(f"Bad row {row}")
        seen.add(sample)
        if mode == "replay":
            times[key].append(float(row["ns_per_op"]))
            allocations[key][fork].append(float(row["bytes_per_op"]))
        elif row["heap"]:
            memory[mode, n, fork][op] = row
        else:
            times[key].append(int(row["ns"]) / count)
            if row["allocated"] and not (mode == "android" and op.startswith("first")):
                allocations[key][fork].append(int(row["allocated"]) / count)
    for (mode, n, _), values in memory.items():
        before, opened = values["heapBaseline"], values["heapOpen"]
        copies, base = values["heapWithCopies"], values["heapBeforeCopies"]
        times[mode, n, "heapOpen", "B"].append(int(opened["heap"]))
        times[mode, n, "openDelta", "B"].append(int(opened["heap"]) - int(before["heap"]))
        delta = int(copies["heap"]) - int(base["heap"])
        times[mode, n, "heldCopy", "B"].append(delta / int(copies["count"]))
        if opened["pss_kb"]:
            times[mode, n, "openPss", "KiB"].append(int(opened["pss_kb"]))
    for key, values in sorted(times.items()):
        # ART reports process-wide allocations in batches. Average all equal-length
        # rounds in each process before taking a median across processes.
        per_fork = [sum(a) / len(a) for a in allocations[key].values()]
        allocated = median(per_fork) if per_fork else None
        if key[0] == "replay":
            allocated = median(v for a in allocations[key].values() for v in a)
        p90 = quantiles(values, n=10, method="inclusive")[8] if len(values) >= 10 else None
        summary = (min(values), median(values), p90, max(values), allocated)
        writer.writerow([*key, len(values), *("" if x is None else round(x, 2) for x in summary)])


if __name__ == "__main__":
    main()
