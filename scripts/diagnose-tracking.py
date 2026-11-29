#!/usr/bin/env python3
"""Diagnostic only: count and time clone tracking calls without changing their semantics."""
import argparse
import importlib.util
import json
from pathlib import Path

spec = importlib.util.spec_from_file_location("population", Path(__file__).with_name("compare-population.py"))
pop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument = pop.instrument
PROBE = """package com.rlclones.clone;

import com.rlclones.RLClones;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import java.util.IdentityHashMap;
import java.util.Arrays;

public final class TrackingProbe {
    private record Position(ServerLevel level, double x, double y, double z, long section) {}
    private static final IdentityHashMap<ClonePlayer, Position> last = new IdentityHashMap<>();
    private static final long[] calls = new long[2], samePosition = new long[2],
        sameSection = new long[2], nanos = new long[2], crossSection = new long[2],
        unknown = new long[2];
    public static void reset() {
        last.clear();
        for (long[] a : new long[][] {calls, samePosition, sameSection, nanos, crossSection, unknown})
            Arrays.fill(a, 0L);
    }
    public static void move(ClonePlayer c, int phase) {
        Position now = new Position(c.serverLevel(), c.getX(), c.getY(), c.getZ(), SectionPos.of(c).asLong());
        Position prev = last.put(c, now);
        calls[phase]++;
        if (prev == null) unknown[phase]++;
        else if (prev.level == now.level && prev.section == now.section) {
            sameSection[phase]++;
            if (prev.x == now.x && prev.y == now.y && prev.z == now.z) samePosition[phase]++;
        } else crossSection[phase]++;
        long start = System.nanoTime();
        try { c.serverLevel().getChunkSource().move(c); }
        finally { nanos[phase] += System.nanoTime() - start; }
    }
    public static void report() {
        for (int p = 0; p < 2; p++)
            RLClones.LOGGER.info("TRACKING-PROBE phase={} calls={} samePosition={} sameSection={} crossSection={} unknown={} nanos={}",
                p, calls[p], samePosition[p], sameSection[p], crossSection[p], unknown[p], nanos[p]);
    }
}
"""
def replace_once(path, old, new):
    s = path.read_text(encoding="utf-8")
    if s.count(old) != 1:
        raise RuntimeError(f"Unexpected anchor in {path}: {old!r}")
    path.write_text(s.replace(old, new, 1), encoding="utf-8")

def instrument(work):
    original_instrument(work)
    folder = work / "src/main/java/com/rlclones/clone"
    (folder / "TrackingProbe.java").write_text(PROBE, encoding="utf-8")
    replace_once(folder / "ClonePlayer.java", "this.serverLevel().getChunkSource().move(this);",
                 "TrackingProbe.move(this, 0);")
    replace_once(folder / "CloneManager.java", "c.serverLevel().getChunkSource().move(c);",
                 "TrackingProbe.move(c, 1);")
    path = work / pop.SOURCE
    replace_once(path, "            if (tick[0] > 400 && tick[0] % 20 == 0) {",
                 "            if (tick[0] == 400) com.rlclones.clone.TrackingProbe.reset();\n"
                 "            if (tick[0] > 400 && tick[0] % 20 == 0) {")
    replace_once(path, '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());',
                 '                    com.rlclones.clone.TrackingProbe.report();\n'
                 '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());')

def main():
    import re
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision", required=True)
    p.add_argument("--count", type=int, choices=[300,400], required=True)
    p.add_argument("--output", type=Path, required=True)
    a = p.parse_args()
    repo = Path(pop.git(Path.cwd(), "rev-parse", "--show-toplevel"))
    revision = pop.git(repo, "rev-parse", "--verify", a.revision + "^{commit}")
    pop.instrument = instrument
    result = pop.run_one(repo, revision, a.output, a.count, 2400, "rlclones", 3600)
    log = (a.output / "latest.log").read_text(encoding="utf-8", errors="replace")
    rows = re.findall(r"TRACKING-PROBE phase=(\d+) calls=(\d+) samePosition=(\d+) sameSection=(\d+) crossSection=(\d+) unknown=(\d+) nanos=(\d+)", log)
    if [int(row[0]) for row in rows] != [0,1]:
        raise RuntimeError("Expected two tracking phase reports")
    phases = []
    for row in rows:
        phase,calls,same,section,cross,unknown,nanos = map(int,row)
        if calls <= 0 or same > section or section + cross + unknown != calls:
            raise RuntimeError("Invalid tracking counters")
        phases.append(dict(phase=["clone_tick","manager_tick"][phase],calls=calls,
            same_position=same,same_section=section,cross_section=cross,unknown=unknown,
            measured_move_millis=nanos/1e6, same_position_fraction=same/calls,
            same_section_fraction=section/calls))
    report = dict(revision=revision, population=result, phases=phases,
        warning="Equal positions or sections do not prove tracking work is redundant; other entities and Forge hooks may change between calls. Timing includes instrumentation overhead.")
    (a.output / "tracking-probe.json").write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(report,indent=2))
if __name__ == "__main__":
    main()
