#!/usr/bin/env python3
"""Compare a narrowly scoped tracking-range fast path; never suppress tracking updates.
An audit run checks the original calculation against the proposed result.
Temporary worktrees only; no production mixin changes.
"""
import argparse
import importlib.util
import json
import re
import sys
from pathlib import Path

spec=importlib.util.spec_from_file_location("population",Path(__file__).with_name("compare-population.py"))
pop=importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument, original_run=pop.instrument,pop.run_one
variant="unchanged"
FIELDS="""
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private int range;
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    Entity entity;

    @org.spongepowered.asm.mixin.Shadow
    private int scaledRange(int blocks) { throw new AssertionError(); }

    private boolean rlclones$plainCloneWithoutPassengers() {
        return entity.getClass() == com.rlclones.clone.ClonePlayer.class && entity.getPassengers().isEmpty();
    }
"""
AUDIT="""
    @org.spongepowered.asm.mixin.injection.Inject(method="getEffectiveRange", at=@At("RETURN"))
    private void rlclones$auditRange(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
        if (!rlclones$plainCloneWithoutPassengers()) return;
        com.rlclones.clone.TrackingRangeProbe.checked++;
        int expected=scaledRange(range);
        if (cir.getReturnValueI()!=expected) {
            com.rlclones.clone.TrackingRangeProbe.mismatches++;
            throw new IllegalStateException("Tracking-range proof mismatch: "+cir.getReturnValueI()+" != "+expected);
        }
    }
"""
FAST="""
    @org.spongepowered.asm.mixin.injection.Inject(method="getEffectiveRange", at=@At("HEAD"), cancellable=true)
    private void rlclones$fastRange(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
        if (rlclones$plainCloneWithoutPassengers()) {
            com.rlclones.clone.TrackingRangeProbe.checked++;
            cir.setReturnValue(scaledRange(range));
        }
    }
"""
PROBE="""package com.rlclones.clone;
public final class TrackingRangeProbe {
    public static long checked, mismatches;
    public static void reset() { checked=mismatches=0; }
    public static void report() {
        com.rlclones.RLClones.LOGGER.info("TRACKING-RANGE checked={} mismatches={}",checked,mismatches);
    }
}
"""
def replace_once(path,old,new):
    s=path.read_text(encoding="utf-8")
    if s.count(old)!=1: raise RuntimeError("Unexpected source anchor: "+str(path))
    path.write_text(s.replace(old,new,1),encoding="utf-8")

def instrument(work):
    original_instrument(work)
    if variant=="unchanged": return
    folder=work/"src/main/java/com/rlclones"
    (folder/"clone/TrackingRangeProbe.java").write_text(PROBE,encoding="utf-8")
    p=folder/"mixin/TrackedEntityPassengersMixin.java"
    anchor="public abstract class TrackedEntityPassengersMixin {"
    replace_once(p,anchor,anchor+FIELDS+(AUDIT if variant=="audit" else FAST))
    p=work/pop.SOURCE
    replace_once(p,"            if (tick[0] > 400 && tick[0] % 20 == 0) {",
        "            if (tick[0] == 400) com.rlclones.clone.TrackingRangeProbe.reset();\n"
        "            if (tick[0] > 400 && tick[0] % 20 == 0) {")
    replace_once(p,'                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());',
        '                    com.rlclones.clone.TrackingRangeProbe.report();\n'
        '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());')

def collect(repo,sha,output,count,ticks,seed,timeout):
    result=original_run(repo,sha,output,count,ticks,seed,timeout)
    result.update(range_variant=variant,range_checked=None,range_mismatches=None)
    if variant!="unchanged":
        log=(output/"latest.log").read_text(encoding="utf-8",errors="replace")
        rows=re.findall(r"TRACKING-RANGE checked=(\d+) mismatches=(\d+)",log)
        if len(rows)!=1 or int(rows[0][0])<=0 or int(rows[0][1])!=0:
            raise RuntimeError("Range check failed or inconclusive")
        result.update(range_checked=int(rows[0][0]),range_mismatches=int(rows[0][1]))
    (output/"metrics.json").write_text(json.dumps(result,indent=2)+"\n",encoding="utf-8")
    return result

def run_pair(repo,sha,output,count,ticks,seed,timeout):
    global variant
    variant="fast" if output.name.endswith("-candidate") else "unchanged"
    return collect(repo,sha,output,count,ticks,seed,timeout)

def main():
    global variant
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision",required=True)
    p.add_argument("--count",type=int,choices=[300,400],required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    repo=Path(pop.git(Path.cwd(),"rev-parse","--show-toplevel"))
    revision=pop.git(repo,"rev-parse","--verify",a.revision+"^{commit}")
    a.output.mkdir(parents=True,exist_ok=False)
    pop.instrument=instrument
    variant="audit"
    print(json.dumps(collect(repo,revision,a.output/"audit",a.count,2400,"rlclones",3600),indent=2))
    pop.run_one=run_pair
    sys.argv=[sys.argv[0],"--baseline",revision,"--candidate",revision,"--counts",str(a.count),
        "--ticks","2400","--repeats","3","--seed","rlclones","--timeout","3600","--output",str(a.output/"comparison")]
    pop.main()
    print((a.output/"comparison/comparison.csv").read_text(encoding="utf-8"))
    print("EXPERIMENT ONLY: preserves tracking calls, but mixed-mod Mixin compatibility and gameplay equivalence require further tests.")
if __name__=="__main__":main()
