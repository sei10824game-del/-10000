#!/usr/bin/env python3
"""Conservative performance screening. Never merges code or claims behavioral equivalence."""
import argparse
import csv
import json
import math
import statistics
from pathlib import Path

def assess(path):
    rows = list(csv.DictReader(path.open(encoding="utf-8", newline="")))
    groups = {}
    for row in rows:
        count = int(row["spawned"])
        key = (count, int(row["repeat"]))
        pair = groups.setdefault(key, {})
        if row["version"] not in ("baseline", "candidate") or row["version"] in pair:
            raise ValueError("invalid or duplicate version")
        pair[row["version"]] = row
    if not groups:
        raise ValueError("no measurements")
    out = []
    for count in sorted({k[0] for k in groups}):
        pairs = [v for k,v in sorted(groups.items()) if k[0]==count]
        if len(pairs)<3 or any(set(p)!={"baseline","candidate"} for p in pairs):
            raise ValueError("need at least three complete pairs per population")
        keys = ("mean_sampled_mspt","p95_sampled_mspt","mean_sampled_heap_mib")
        ratios = {k: [] for k in keys}
        gone = []
        errors = []
        for pair in pairs:
            a,b=pair["baseline"],pair["candidate"]
            if any(a[k]!=b[k] for k in ("site","spawned","ticks","samples")):
                raise ValueError("comparison conditions differ")
            for k in keys:
                x,y=float(a[k]),float(b[k])
                if not math.isfinite(x) or not math.isfinite(y) or x<=0 or y<0:
                    raise ValueError("invalid metric")
                ratios[k].append(y/x-1)
            gone.append(int(b["gone"])-int(a["gone"]))
            errors.append(max(int(a["errors"]),int(b["errors"])))
        median={k:statistics.median(v) for k,v in ratios.items()}
        reasons=[]
        if any(g>0 for g in gone): reasons.append("more missing agents in at least one pair")
        if any(e>0 for e in errors): reasons.append("baseline or candidate runtime errors")
        if median[keys[0]]>=-0.02: reasons.append("median paired mean MSPT reduction below 2%")
        if any(r>0.02 for r in ratios[keys[0]]): reasons.append("a paired mean MSPT regression above 2%")
        if median[keys[1]]>0.02: reasons.append("sampled p95 MSPT regression above 2%")
        if median[keys[2]]>0.02: reasons.append("mean sampled heap regression above 2%")
        out.append({"clones":count,"pairs":len(pairs),"median_change_pct":{k:round(v*100,3) for k,v in median.items()},
                    "missing_delta_by_pair":gone,"decision":"hold" if reasons else "performance_candidate",
                    "reasons":reasons,"behavior_equivalence":"not established by soak metrics"})
    return out

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv",type=Path)
    args=parser.parse_args()
    result=assess(args.csv)
    print(json.dumps(result,indent=2))
