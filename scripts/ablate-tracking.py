#!/usr/bin/env python3
"""Experimental ablation only. Never ship this patch without tracking/packet compatibility tests."""
import argparse
import importlib.util
import json
import re
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("population", Path(__file__).with_name("compare-population.py"))
pop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument, original_run = pop.instrument, pop.run_one
candidate = False
HELPER = """package com.rlclones.clone;

import com.rlclones.RLClones;
import net.minecraft.server.level.ServerLevel;
import java.util.WeakHashMap;

public final class ExperimentalTracking {
    private record Snapshot(ServerLevel level, long time, double x, double y, double z,
                            boolean spectator, boolean alive, boolean removed) {
        static Snapshot capture(ClonePlayer c) {
            return new Snapshot(c.serverLevel(), c.serverLevel().getGameTime(),
                c.getX(), c.getY(), c.getZ(), c.isSpectator(), c.isAlive(), c.isRemoved());
        }
        boolean matches(ClonePlayer c) {
            return level == c.serverLevel() && c.serverLevel().getGameTime() - time == 1
                && x == c.getX() && y == c.getY() && z == c.getZ()
                && spectator == c.isSpectator() && alive && c.isAlive()
                && !removed && !c.isRemoved();
        }
    }
    private static final WeakHashMap<ClonePlayer, Snapshot> previousManagerMove = new WeakHashMap<>();
    private static long skipped, retained, manager;
    public static void reset() {
        previousManagerMove.clear();
        skipped = retained = manager = 0;
    }
    public static void individual(ClonePlayer c) {
        Snapshot prev = previousManagerMove.remove(c);
        if (prev != null && prev.matches(c)) {
            skipped++;
            return;
        }
        retained++;
        c.serverLevel().getChunkSource().move(c);
    }
    public static void manager(ClonePlayer c) {
        Snapshot before = Snapshot.capture(c);
        c.serverLevel().getChunkSource().move(c);
        previousManagerMove.put(c, before);
        manager++;
    }
    public static void report() {
        RLClones.LOGGER.info("TRACKING-ABLATION skipped={} retained={} manager={}", skipped, retained, manager);
    }
}
"""
def replace_once(path, old, new):
    s = path.read_text(encoding="utf-8")
    if s.count(old) != 1:
        raise RuntimeError(f"Unexpected source anchor: {path}: {old!r}")
    path.write_text(s.replace(old, new, 1), encoding="utf-8")

def instrument(work):
    original_instrument(work)
    if not candidate:
        return
    folder = work / "src/main/java/com/rlclones/clone"
    (folder / "ExperimentalTracking.java").write_text(HELPER, encoding="utf-8")
    replace_once(folder / "ClonePlayer.java", "this.serverLevel().getChunkSource().move(this);",
                 "ExperimentalTracking.individual(this);")
    replace_once(folder / "CloneManager.java", "c.serverLevel().getChunkSource().move(c);",
                 "ExperimentalTracking.manager(c);")
    path = work / pop.SOURCE
    replace_once(path, "            if (tick[0] > 400 && tick[0] % 20 == 0) {",
                 "            if (tick[0] == 400) com.rlclones.clone.ExperimentalTracking.reset();\n"
                 "            if (tick[0] > 400 && tick[0] % 20 == 0) {")
    replace_once(path, '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());',
                 '                    com.rlclones.clone.ExperimentalTracking.report();\n'
                 '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());')

def run(repo,sha,output,count,ticks,seed,timeout):
    global candidate
    candidate = output.name.endswith("-candidate")
    result = original_run(repo,sha,output,count,ticks,seed,timeout)
    result.update(tracking_variant="guarded_skip" if candidate else "unchanged",
                  skipped=0, retained=None, manager=None)
    if candidate:
        log = (output/"latest.log").read_text(encoding="utf-8",errors="replace")
        rows = re.findall(r"TRACKING-ABLATION skipped=(\d+) retained=(\d+) manager=(\d+)",log)
        if len(rows) != 1:
            raise RuntimeError("Missing tracking ablation report")
        skipped, retained, manager = map(int, rows[0])
        if skipped <= 0 or manager <= 0:
            raise RuntimeError("Experimental guard did not execute")
        result.update(skipped=skipped,retained=retained,manager=manager)
    (output/"metrics.json").write_text(json.dumps(result,indent=2)+"\n",encoding="utf-8")
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision",required=True)
    p.add_argument("--count",type=int,choices=[300,400],required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    pop.instrument=instrument
    pop.run_one=run
    sys.argv=[sys.argv[0],"--baseline",a.revision,"--candidate",a.revision,
              "--counts",str(a.count),"--ticks","2400","--repeats","3","--seed","rlclones",
              "--timeout","3600","--output",str(a.output)]
    pop.main()
    print((a.output/"comparison.csv").read_text(encoding="utf-8"))
    print("EXPERIMENT ONLY: performance and survival are not proof of packet/tracking equivalence.")
if __name__ == "__main__":
    main()
