#!/usr/bin/env python3
"""Summarize baseline-vs-baseline variation and ranked measured clone-section costs."""
import argparse
import csv
import json
import math
import re
import statistics
from pathlib import Path

FIELDS=("mean_sampled_mspt","p95_sampled_mspt","mean_sampled_heap_mib")
SECTIONS=("total","perception","watcher","reflexes","trap","hazard","strategy","motor","decide","pathing","p.entities","p.vision","p.blocks")

def median(xs):
    return round(statistics.median(xs),3)

def summarize(rows):
    groups={}
    for row in rows:
        groups.setdefault(int(row["spawned"]),[]).append(row)
    report=[]
    for count,records in sorted(groups.items()):
        pairs={}
        for row in records:
            if row["version"] in pairs.setdefault(row["repeat"],{}):
                raise ValueError("duplicate row")
            pairs[row["repeat"]][row["version"]]=row
        if len(pairs)<3:raise ValueError("at least three control pairs required")
        ratios={k:[] for k in FIELDS}
        profiles=[]
        options={}
        for repeat,pair in pairs.items():
            a,b=pair["baseline"],pair["candidate"]
            for field in ("sha","site","spawned","ticks","samples"):
                if a[field]!=b[field]:raise ValueError("not identical controls: "+field)
            for k in FIELDS:
                aa,bb=float(a[k]),float(b[k])
                if not math.isfinite(aa) or not math.isfinite(bb) or aa<=0 or bb<=0:
                    raise ValueError("invalid metric "+k)
                ratios[k].append(100*(bb/aa-1))
            for row in (a,b):
                text=row["prof"]
                before,sep,after=text.partition("| by option")
                if not sep:raise ValueError("missing profile")
                values=dict((k,int(v)) for k,v in re.findall(r"([a-z.]+)=(\d+)us",before))
                if any(k not in values for k in SECTIONS):raise ValueError("incomplete profile")
                profiles.append(values)
                for name,us,share in re.findall(r"([A-Z_]+)=(\d+)us/(\d+)%",after):
                    options.setdefault(name,[]).append(int(us)*int(share)/100)
        sections={k:median([p[k] for p in profiles]) for k in SECTIONS}
        report.append({
            "clones":count,"pairs":len(pairs),"same_revision":records[0]["sha"],
            "control_variation_percent":{k:{"signed_by_pair":[round(v,3) for v in vs],
                "median_absolute":median([abs(v) for v in vs]),
                "maximum_absolute":round(max(abs(v) for v in vs),3)} for k,vs in ratios.items()},
            "section_median_microseconds_per_clone_tick":sections,
            "ranked_nonexclusive_sections":sorted(
                [{"section":k,"us":v} for k,v in sections.items() if k!="total"],
                key=lambda row:-row["us"]),
            "options_median_weighted_us_approx":sorted(
                [{"option":k,"us":median(v),"observed_runs":len(v)} for k,v in options.items()],
                key=lambda row:-row["us"]),
            "gone_by_run":[int(r["gone"]) for r in records],
            "errors_by_run":[int(r["errors"]) for r in records],
        })
    return {"scope":"same revision, same world seed, independent AI randomness; sampled MSPT, used heap; nested profiler sections overlap; integer microseconds and option shares truncated; observed options only. Not a deterministic replay or confidence interval.",
            "populations":report}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("csv",type=Path)
    args=p.parse_args()
    with args.csv.open(newline="",encoding="utf-8") as f: result=summarize(list(csv.DictReader(f)))
    print(json.dumps(result,indent=2))

if __name__=="__main__":
    main()
