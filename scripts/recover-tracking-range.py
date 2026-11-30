#!/usr/bin/env python3
"""Recover independently valid paired observations; rerun only incomplete pairs."""
import argparse
import csv
import importlib.util
import json
import re
import shutil
from pathlib import Path

spec=importlib.util.spec_from_file_location("tracking_range",Path(__file__).with_name("compare-tracking-range.py"))
experiment=importlib.util.module_from_spec(spec)
spec.loader.exec_module(experiment)
pop=experiment.pop

def recover(folder,count,variant,revision,require_metrics=True):
    metrics=folder/"metrics.json"
    if require_metrics and not metrics.is_file():
        # No durable evidence that Gradle completed and the original runner accepted it.
        return None
    saved=json.loads(metrics.read_text()) if metrics.is_file() else {}
    if saved.get("sha")!=revision or saved.get("range_variant")!=variant:
        return None
    for name in ("latest.log","console.log"):
        file=folder/name
        if not file.is_file(): continue
        log=file.read_text(encoding="utf-8",errors="replace")
        try: result=pop.parse(log,count,2400)
        except RuntimeError as exc:
            print(f"{folder.name}/{name}: {exc}",flush=True)
            continue
        if result["errors"]!=0:
            raise RuntimeError(f"AI errors in {folder.name}")
        if variant!="unchanged":
            rows=re.findall(r"TRACKING-RANGE checked=(\d+) mismatches=(\d+)",log)
            if len(rows)!=1 or int(rows[0][0])<=0 or int(rows[0][1])!=0: continue
            result.update(range_checked=int(rows[0][0]),range_mismatches=0)
        else: result.update(range_checked=None,range_mismatches=None)
        result.update(sha=revision,range_variant=variant)
        for k,v in result.items():
            if saved.get(k)!=v: raise RuntimeError(f"Saved metrics do not match parsed log: {folder.name} {k}")
        return result
    return None

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision",required=True)
    p.add_argument("--count",type=int,choices=[300,400],required=True)
    p.add_argument("--previous",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    repo=Path(pop.git(Path.cwd(),"rev-parse","--show-toplevel"))
    revision=pop.git(repo,"rev-parse","--verify",a.revision+"^{commit}")
    a.output.mkdir(parents=True,exist_ok=False)
    audit=recover(a.previous/"audit",a.count,"audit",revision)
    if not audit: raise RuntimeError("Prior range audit not recoverable; refuse fast path")
    print(f"Validated prior audit: {audit['range_checked']} checks, zero mismatches",flush=True)
    pop.instrument=experiment.instrument
    results=[]
    for repeat in range(1,4):
        order=["baseline","candidate"] if repeat%2 else ["candidate","baseline"]
        pair={}
        for version in order:
            name=f"{a.count}-{repeat}-{version}"
            variant="fast" if version=="candidate" else "unchanged"
            old=a.previous/"comparison"/name
            pair[version]=recover(old,a.count,variant,revision)
        if not all(pair.values()):
            # Keep pairs on the same runner and rerun both when either is incomplete.
            for version in order:
                name=f"{a.count}-{repeat}-{version}"
                print(f"Rerunning full pair {name}",flush=True)
                experiment.variant="fast" if version=="candidate" else "unchanged"
                pair[version]=experiment.collect(repo,revision,a.output/name,a.count,2400,"rlclones",3600)
                if pair[version]["errors"]!=0: raise RuntimeError("AI errors in fresh run")
            source="fresh_pair"
        else: source="prior_pair"
        if pair["baseline"]["site"]!=pair["candidate"]["site"]: raise RuntimeError("Soak sites differ")
        for version in ("baseline","candidate"):
            results.append(dict(version=version,repeat=repeat,source=source,**pair[version]))
        with (a.output/"comparison.csv").open("w",newline="",encoding="utf-8") as f:
            writer=csv.DictWriter(f,fieldnames=list(results[0]))
            writer.writeheader()
            writer.writerows(results)
        print(f"Accepted pair {repeat}: {source}, baseline={pair['baseline']['mean_sampled_mspt']}, candidate={pair['candidate']['mean_sampled_mspt']}",flush=True)
    print((a.output/"comparison.csv").read_text())
if __name__=="__main__":main()
