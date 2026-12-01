#!/usr/bin/env python3
"""Conservative performance gate; never interpret a benchmark pass as behavioral parity."""
import argparse
import csv
import json
import math
import statistics
from pathlib import Path

def evaluate(rows, count, repeats, baseline, candidate):
    expected = {(v, r) for v in ("baseline", "candidate") for r in range(1, repeats + 1)}
    pairs = {}
    for row in rows:
        key = (row["version"], int(row["repeat"]))
        if key not in expected or key in pairs:
            raise ValueError("Unexpected or duplicate run")
        version, _ = key
        if row["sha"] != (baseline if version == "baseline" else candidate):
            raise ValueError("Wrong revision")
        if int(row["spawned"]) != count or int(row["ticks"]) != 2400 or int(row["errors"]) != 0:
            raise ValueError("Wrong population, duration or AI error")
        for name in ("mean_wall_ms_per_tick", "mean_sampled_mspt", "worst_20_tick_window_ms_per_tick", "mean_sampled_heap_mib"):
            x = float(row[name])
            if not math.isfinite(x) or x <= 0:
                raise ValueError("Invalid metric: " + name)
        pairs[key] = row
    if set(pairs) != expected:
        raise ValueError("Incomplete comparisons")
    def ratios(metric):
        return [float(pairs["candidate", i][metric]) / float(pairs["baseline", i][metric]) for i in range(1, repeats + 1)]
    wall = ratios("mean_wall_ms_per_tick")
    mspt = ratios("mean_sampled_mspt")
    worst = ratios("worst_20_tick_window_ms_per_tick")
    heap = ratios("mean_sampled_heap_mib")
    report = {
        "population": count, "pairs": repeats,
        "wall_improvement_percent": 100 * (1 - statistics.median(wall)),
        "mspt_improvement_percent": 100 * (1 - statistics.median(mspt)),
        "worst_window_change_percent": 100 * (statistics.median(worst) - 1),
        "mean_heap_change_percent": 100 * (statistics.median(heap) - 1),
        "wall_pair_ratios": wall,
        "candidate_gone": [int(pairs["candidate", i]["gone"]) for i in range(1, repeats + 1)],
        "baseline_gone": [int(pairs["baseline", i]["gone"]) for i in range(1, repeats + 1)],
        "note": "Same world seed does not fix AI randomness; these are throughput gates, not deterministic behavior or mixed-MOD compatibility evidence."
    }
    report["performance_pass"] = (
        statistics.median(wall) <= .97 and sum(x < 1 for x in wall) > repeats / 2
        and statistics.median(mspt) <= 1.02
        and statistics.median(worst) <= 1.05 and statistics.median(heap) <= 1.05
    )
    return report

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("csv", type=Path)
    p.add_argument("--count", type=int, required=True)
    p.add_argument("--repeats", type=int, default=3)
    p.add_argument("--baseline", required=True)
    p.add_argument("--candidate", required=True)
    a = p.parse_args()
    if a.repeats < 3:
        p.error("at least three pairs required")
    with a.csv.open(newline="", encoding="utf-8") as f:
        result = evaluate(list(csv.DictReader(f)), a.count, a.repeats, a.baseline, a.candidate)
    print(json.dumps(result, indent=2))
    if not result["performance_pass"]:
        raise SystemExit("Performance gate not met")

if __name__ == "__main__":
    main()
