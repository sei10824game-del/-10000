#!/usr/bin/env python3
"""Observe actual Forge tracking events and synthetic sound deliveries during would-be skips.
No update is skipped; temporary instrumentation is discarded after the run.
"""
import argparse
import importlib.util
import json
import re
from pathlib import Path

spec=importlib.util.spec_from_file_location("ablate",Path(__file__).with_name("ablate-tracking.py"))
ablate=importlib.util.module_from_spec(spec)
spec.loader.exec_module(ablate)
pop=ablate.pop

def replace_once(s,old,new):
    if s.count(old)!=1: raise RuntimeError("Unexpected source anchor: "+old)
    return s.replace(old,new,1)

def instrument(work):
    ablate.candidate=True
    ablate.instrument(work)
    folder=work/"src/main/java/com/rlclones/clone"
    p=folder/"ExperimentalTracking.java"
    s=p.read_text(encoding="utf-8")
    s=replace_once(s,"public final class ExperimentalTracking {", """@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = "rlclones", bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.FORGE)
public final class ExperimentalTracking {
    // 0: guarded individual call; 1: retained individual; 2: manager.
    private static final ThreadLocal<Integer> phase = new ThreadLocal<>();
    private static final long[] starts = new long[3], stops = new long[3],
        packets = new long[3], sounds = new long[3];
    private static long allStarts, allStops;
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void start(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (event.getEntity().level().isClientSide) return;
        allStarts++;
        Integer p = phase.get();
        if (p != null) starts[p]++;
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void stop(net.minecraftforge.event.entity.player.PlayerEvent.StopTracking event) {
        if (event.getEntity().level().isClientSide) return;
        allStops++;
        Integer p = phase.get();
        if (p != null) stops[p]++;
    }
    public static void packet(net.minecraft.network.protocol.Packet<?> packet) {
        Integer p = phase.get();
        if (p == null) return;
        packets[p]++;
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSoundEntityPacket) sounds[p]++;
    }
    private static void observedMove(ClonePlayer c, int p) {
        Integer before = phase.get();
        phase.set(p);
        try { c.serverLevel().getChunkSource().move(c); }
        finally {
            if (before == null) phase.remove();
            else phase.set(before);
        }
    }""")
    s=replace_once(s,"        skipped = retained = manager = 0;", """        skipped = retained = manager = 0;
        allStarts = allStops = 0;
        for (long[] a : new long[][] {starts, stops, packets, sounds})
            java.util.Arrays.fill(a, 0L);""")
    s=replace_once(s,"            skipped++;\n            return;", "            skipped++;\n            observedMove(c, 0);\n            return;")
    s=replace_once(s,"        retained++;\n        c.serverLevel().getChunkSource().move(c);","        retained++;\n        observedMove(c, 1);")
    s=replace_once(s,"        Snapshot before = Snapshot.capture(c);\n        c.serverLevel().getChunkSource().move(c);","        Snapshot before = Snapshot.capture(c);\n        observedMove(c, 2);")
    s=replace_once(s,'        RLClones.LOGGER.info("TRACKING-ABLATION skipped={} retained={} manager={}", skipped, retained, manager);', '''        RLClones.LOGGER.info("TRACKING-ABLATION skipped={} retained={} manager={}", skipped, retained, manager);
        for (int p = 0; p < 3; p++)
            RLClones.LOGGER.info("TRACKING-SHADOW phase={} starts={} stops={} packets={} sounds={}",
                p, starts[p], stops[p], packets[p], sounds[p]);
        RLClones.LOGGER.info("TRACKING-CONTROL starts={} stops={}", allStarts, allStops);''')
    p.write_text(s,encoding="utf-8")
    ablate.replace_once(folder/"CloneConnection.java","        ClonePlayer ears = owner;",
        "        ExperimentalTracking.packet(packet);\n        ClonePlayer ears = owner;")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision",required=True)
    p.add_argument("--count",type=int,choices=[300,400],required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    repo=Path(pop.git(Path.cwd(),"rev-parse","--show-toplevel"))
    revision=pop.git(repo,"rev-parse","--verify",a.revision+"^{commit}")
    pop.instrument=instrument
    result=pop.run_one(repo,revision,a.output,a.count,2400,"rlclones",3600)
    log=(a.output/"latest.log").read_text(encoding="utf-8",errors="replace")
    guard=re.findall(r"TRACKING-ABLATION skipped=(\d+) retained=(\d+) manager=(\d+)",log)
    rows=re.findall(r"TRACKING-SHADOW phase=(\d+) starts=(\d+) stops=(\d+) packets=(\d+) sounds=(\d+)",log)
    control=re.findall(r"TRACKING-CONTROL starts=(\d+) stops=(\d+)",log)
    if len(guard)!=1 or [int(r[0]) for r in rows]!=[0,1,2] or len(control)!=1:
        raise RuntimeError("Missing shadow reports")
    eligible,retained,manager=map(int,guard[0])
    global_starts,global_stops=map(int,control[0])
    if eligible<=0 or manager<=0 or global_starts+global_stops<=0:
        raise RuntimeError("No eligible calls or no observed global tracking events; inconclusive control")
    phases=[]
    for row in rows:
        i,starts,stops,packets,sounds=map(int,row)
        if sounds>packets: raise RuntimeError("Invalid packet counts")
        phases.append(dict(phase=["would_skip","retained","manager"][i],
                           calls=[eligible,retained,manager][i],starts=starts,stops=stops,packets=packets,sounds=sounds))
    observed=phases[0]
    report=dict(revision=revision,population=result,phases=phases,
                global_starts=global_starts,global_stops=global_stops,
                decision="observed_side_effects_do_not_skip" if observed["starts"] or observed["stops"] or observed["packets"] else "no_observed_effects_not_proof",
                limitation="Only Forge tracking events and synthetic connection packets are observed, not all recipient changes, real-client packets, or cross-mod behavior. All moves executed.")
    (a.output/"tracking-shadow.json").write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(report,indent=2))
if __name__=="__main__":main()
