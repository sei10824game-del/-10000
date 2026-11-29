#!/usr/bin/env python3
"""Compare GC choices on identical Java 17 game-server source, without changing production flags."""
import argparse
import importlib.util
import json
import re
import sys
from pathlib import Path

spec=importlib.util.spec_from_file_location("population",Path(__file__).with_name("compare-population.py"))
pop=importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument=pop.instrument
original_run=pop.run_one
FLAGS={"g1":"-XX:+UseG1GC","parallel":"-XX:+UseParallelGC","zgc":"-XX:+UseZGC"}
active="g1"
candidate="parallel"

def instrument(work):
    original_instrument(work)
    path=work/"build.gradle"
    source=path.read_text(encoding="utf-8")
    anchor="        gameTestServer {"
    if source.count(anchor)!=1:raise RuntimeError("Forge run configuration changed")
    path.write_text(source.replace(anchor,anchor+"\n            jvmArgs '-Xms512m', '-Xmx3g', '"+FLAGS[active]+"'",1),encoding="utf-8")
    path=work/pop.SOURCE
    source=path.read_text(encoding="utf-8")
    anchor='            if (tick[0] > 400 && tick[0] % 20 == 0) {'
    before,sep,after=source.partition(pop.START)
    if not sep or after.count(anchor)!=1:raise RuntimeError("metric anchor changed")
    probe="""            if(tick[0]==400 || tick[0]==total){
                var beans=java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
                long collections=0,millis=0;
                for(var bean:beans){
                    collections+=Math.max(0,bean.getCollectionCount());
                    millis+=Math.max(0,bean.getCollectionTime());
                }
                RLClones.LOGGER.info("SOAK-GC tick={} count={} millis={} flags={}",tick[0],collections,millis,
                    java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());
            }
"""
    path.write_text(before+sep+after.replace(anchor,probe+anchor,1),encoding="utf-8")

def run(repo,sha,output,count,ticks,seed,timeout):
    global active
    active="g1" if output.name.endswith("-baseline") else candidate
    result=original_run(repo,sha,output,count,ticks,seed,timeout)
    log=(output/"latest.log").read_text(encoding="utf-8",errors="replace")
    rows=re.findall(r"SOAK-GC tick=(\d+) count=(\d+) millis=(\d+) flags=(.*)",log)
    if [int(r[0]) for r in rows]!=[400,ticks]:raise RuntimeError("missing GC samples")
    for row in rows:
        if not all(flag in row[3] for flag in (FLAGS[active],"-Xms512m","-Xmx3g")):
            raise RuntimeError("game JVM flags not verified: "+row[3])
    result.update(gc=active,gc_collections=int(rows[1][1])-int(rows[0][1]),
                  gc_collection_millis=int(rows[1][2])-int(rows[0][2]))
    (output/"metrics.json").write_text(json.dumps(result,indent=2)+"\n",encoding="utf-8")
    return result

def main():
    global candidate
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--collector",choices=["parallel","zgc"],required=True)
    p.add_argument("--revision",required=True)
    p.add_argument("--counts",type=int,nargs="+",default=[100,300])
    p.add_argument("--output",type=Path,required=True)
    p.add_argument("--repeats",type=int,default=3)
    a=p.parse_args()
    candidate=a.collector
    pop.instrument=instrument
    pop.run_one=run
    sys.argv=[sys.argv[0],"--baseline",a.revision,"--candidate",a.revision,"--counts",*[str(n) for n in a.counts],
              "--ticks","2400","--repeats",str(a.repeats),"--seed","rlclones","--timeout","3600","--output",str(a.output)]
    pop.main()
    import csv
    with (a.output/"comparison.csv").open(encoding="utf-8",newline="") as f:
        rows=list(csv.DictReader(f))
    print(json.dumps([{"version":r["version"],"repeat":r["repeat"],"gc":r["gc"],"mspt":r["mean_sampled_mspt"],
        "gc_collections":r["gc_collections"],"gc_collection_millis":r["gc_collection_millis"]} for r in rows],indent=2))

if __name__=="__main__":main()
