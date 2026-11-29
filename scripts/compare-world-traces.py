#!/usr/bin/env python3
"""Sample exact actor state separately from performance runs; baseline control detects nondeterminism."""
import argparse
import importlib.util
import json
import re
from pathlib import Path

spec=importlib.util.spec_from_file_location("population",Path(__file__).with_name("compare-population.py"))
pop=importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original=pop.instrument
ANCHOR="            try {\n                if (tick[0] % 1200 == 0) {"
TRACE="""            try {
                if (tick[0] % 20 == 0) {
                    StringBuilder sample=new StringBuilder();
                    for (String n : names) {
                        ClonePlayer live=manager(h).byName(n);
                        if(live==null||!live.isAlive()){sample.append("gone;");continue;}
                        var inv=live.getInventory();
                        var vel=live.getDeltaMovement();
                        sample.append(Double.doubleToRawLongBits(live.getX())).append(',')
                            .append(Double.doubleToRawLongBits(live.getY())).append(',')
                            .append(Double.doubleToRawLongBits(live.getZ())).append(',')
                            .append(Double.doubleToRawLongBits(vel.x)).append(',')
                            .append(Double.doubleToRawLongBits(vel.y)).append(',')
                            .append(Double.doubleToRawLongBits(vel.z)).append(',')
                            .append(Float.floatToRawIntBits(live.getHealth())).append(',')
                            .append(live.getFoodData().getFoodLevel()).append(',')
                            .append(Float.floatToRawIntBits(live.getFoodData().getSaturationLevel())).append(',')
                            .append(Float.floatToRawIntBits(live.getYRot())).append(',')
                            .append(Float.floatToRawIntBits(live.getYHeadRot())).append(',')
                            .append(Float.floatToRawIntBits(live.getXRot())).append(',')
                            .append(inv.selected).append(',').append(live.controller().option()).append('|');
                        for(int slot=0;slot<inv.getContainerSize();slot++){
                            var item=inv.getItem(slot);
                            sample.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()))
                                .append(':').append(item.getCount()).append(':').append(item.getDamageValue()).append(',');
                        }
                        sample.append(';');
                    }
                    try {
                        var digest=java.security.MessageDigest.getInstance("SHA-256");
                        String hash=java.util.HexFormat.of().formatHex(digest.digest(sample.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                        RLClones.LOGGER.info("SOAK-STATE tick={} sha256={}",tick[0],hash);
                    } catch (java.security.NoSuchAlgorithmException ex) {throw new IllegalStateException(ex);}
                }
                if (tick[0] % 1200 == 0) {"""

def instrument(work):
    original(work)
    path=work/pop.SOURCE
    source=path.read_text(encoding="utf-8")
    before,sep,after=source.partition(pop.START)
    if not sep or after.count(ANCHOR)!=1:
        raise RuntimeError("trace anchor missing")
    path.write_text(before+sep+after.replace(ANCHOR,TRACE,1),encoding="utf-8")

def read_trace(path,ticks):
    rows=re.findall(r"SOAK-STATE tick=(\d+) sha256=([0-9a-f]{64})",path.read_text(encoding="utf-8",errors="replace"))
    if [int(t) for t,_ in rows]!=list(range(20,ticks+1,20)):
        raise RuntimeError("trace missing or duplicated samples")
    return [v for _,v in rows]

def mismatch(a,b):
    return next((20*(i+1) for i,(x,y) in enumerate(zip(a,b)) if x!=y),None)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline",required=True)
    parser.add_argument("--candidate",default="HEAD")
    parser.add_argument("--output",type=Path,required=True)
    args=parser.parse_args()
    repo=Path(pop.git(Path.cwd(),"rev-parse","--show-toplevel"))
    refs={k:pop.git(repo,"rev-parse","--verify",v+"^{commit}") for k,v in (("baseline",args.baseline),("candidate",args.candidate))}
    out=args.output.resolve()
    out.mkdir(parents=True,exist_ok=False)
    pop.instrument=instrument
    traces={}
    sites={}
    for label,revision in (("baseline-a","baseline"),("baseline-b","baseline"),("candidate","candidate")):
        dest=out/label
        result=pop.run_one(repo,refs[revision],dest,10,1200,"rlclones",3600)
        sites[label]=result["site"]
        traces[label]=read_trace(dest/"latest.log",1200)
    if len(set(sites.values()))!=1:
        raise RuntimeError("different starting sites")
    control=mismatch(traces["baseline-a"],traces["baseline-b"])
    candidate=mismatch(traces["baseline-a"],traces["candidate"])
    report={"baseline_control_first_difference_tick":control,"candidate_first_difference_tick":candidate,
            "decision":"inconclusive_nondeterministic_baseline" if control is not None else
                "sampled_state_difference" if candidate is not None else "sampled_state_match",
            "scope":"sampled positions, velocities, health, hunger, orientation, current option, inventory item/count/damage; not full world, RNG or learned tables",
            "refs":refs}
    (out/"trace-report.json").write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(report,indent=2))

if __name__=="__main__":
    main()
