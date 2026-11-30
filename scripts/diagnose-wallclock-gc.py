#!/usr/bin/env python3
"""Diagnostic soak: measure real elapsed tick intervals and JVM GC, independently of average MSPT."""
import argparse
import importlib.util
import json
from pathlib import Path
import re
import statistics

spec = importlib.util.spec_from_file_location("population", Path(__file__).with_name("compare-population.py"))
pop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument = pop.instrument

ANCHOR = "            if (tick[0] > 400 && tick[0] % 20 == 0) {"
PROBE = """            if (tick[0] >= 400 && tick[0] % 20 == 0) {
                long wallNanos = System.nanoTime();
                long gcCount = 0L, gcMillis = 0L;
                boolean countSupported = true, timeSupported = true;
                for (var gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
                    long count = gc.getCollectionCount(), millis = gc.getCollectionTime();
                    if (count < 0) countSupported = false;
                    else gcCount += count;
                    if (millis < 0) timeSupported = false;
                    else gcMillis += millis;
                }
                RLClones.LOGGER.info("SOAK-WALL tick={} nanos={} gcCount={} gcMillis={}",
                    tick[0], wallNanos, countSupported ? gcCount : -1L, timeSupported ? gcMillis : -1L);
            }
"""

def instrument(work):
    original_instrument(work)
    path = work / pop.SOURCE
    source = path.read_text(encoding="utf-8")
    if source.count(ANCHOR) != 1:
        raise RuntimeError("Wall-clock probe anchor changed")
    path.write_text(source.replace(ANCHOR, PROBE + ANCHOR, 1), encoding="utf-8")

PATTERN = re.compile(r"SOAK-WALL tick=(\d+) nanos=(-?\d+) gcCount=(-?\d+) gcMillis=(-?\d+)")

def summarize(log, ticks):
    rows = [tuple(map(int, match)) for match in PATTERN.findall(log)]
    if [r[0] for r in rows] != list(range(400, ticks + 1, 20)):
        raise RuntimeError("Missing or repeated wall-clock samples")
    elapsed = [b[1] - a[1] for a, b in zip(rows, rows[1:])]
    if not elapsed or any(n <= 0 for n in elapsed):
        raise RuntimeError("Non-increasing monotonic time")
    def delta(index):
        vals = [r[index] for r in rows]
        if any(v < 0 for v in vals):
            return None
        if any(b < a for a, b in zip(vals, vals[1:])):
            raise RuntimeError("Non-monotonic GC counter")
        return vals[-1] - vals[0]
    seconds = sum(elapsed) / 1e9
    return dict(measured_ticks=ticks - 400, elapsed_seconds=seconds,
        achieved_ticks_per_second=(ticks - 400) / seconds,
        mean_wall_ms_per_tick=seconds * 1000 / (ticks - 400),
        median_20_tick_window_ms_per_tick=statistics.median(elapsed) / 20e6,
        worst_20_tick_window_ms_per_tick=max(elapsed) / 20e6,
        gc_collection_count=delta(2), gc_collection_time_ms=delta(3),
        note="GameTest throughput is not necessarily paced at 20 TPS. Wall intervals include all intervening work and probe overhead. GC collection time is JVM-reported, not exclusive stop-the-world time.")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--count", type=int, choices=[100, 200, 300, 400], required=True)
    parser.add_argument("--seed", default="rlclones")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    repo = Path(pop.git(Path.cwd(), "rev-parse", "--show-toplevel"))
    sha = pop.git(repo, "rev-parse", "--verify", args.revision + "^{commit}")
    pop.instrument = instrument
    output = args.output.resolve()
    ticks = 2400
    result = pop.run_one(repo, sha, output, args.count, ticks, args.seed, 7200)
    log = (output / "latest.log").read_text(encoding="utf-8", errors="replace")
    report = dict(population=result, wallclock=summarize(log, ticks))
    (output / "wallclock-gc.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))

if __name__ == "__main__":
    main()
