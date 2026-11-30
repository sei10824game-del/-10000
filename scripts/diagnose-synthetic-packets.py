#!/usr/bin/env python3
"""Count packets delivered to synthetic connections; do not suppress any calls."""
import argparse
import importlib.util
import json
from pathlib import Path
import re

spec = importlib.util.spec_from_file_location("population", Path(__file__).with_name("compare-population.py"))
pop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original_instrument = pop.instrument

PROBE = """package com.rlclones.clone;

import com.rlclones.RLClones;
import net.minecraft.network.protocol.Packet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Comparator;

public final class PacketAudit {
    private record Key(Class<?> packet, boolean hasOwner) {}
    private record Site(Key key, String caller) {}
    private static final ConcurrentHashMap<Key, LongAdder> counts = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Site, LongAdder> sites = new ConcurrentHashMap<>();
    private static volatile boolean enabled;
    public static void reset() {
        enabled = false;
        counts.clear();
        sites.clear();
        enabled = true;
    }
    public static void record(Packet<?> packet, boolean hasOwner) {
        if (!enabled || packet == null) return;
        Key key = new Key(packet.getClass(), hasOwner);
        counts.computeIfAbsent(key, ignored -> new LongAdder()).increment();
        // Sample stack traces independently of the game RNG; never change packet delivery.
        if (ThreadLocalRandom.current().nextInt(4096) != 0) return;
        String caller = StackWalker.getInstance().walk(frames -> frames
            .filter(f -> !f.getClassName().equals(PacketAudit.class.getName()))
            .filter(f -> !f.getClassName().equals(CloneConnection.class.getName()))
            .filter(f -> !f.getClassName().equals("net.minecraft.server.network.ServerGamePacketListenerImpl"))
            .limit(5)
            .map(f -> f.getClassName() + "#" + f.getMethodName())
            .collect(java.util.stream.Collectors.joining(";")));
        sites.computeIfAbsent(new Site(key, caller), ignored -> new LongAdder()).increment();
    }
    public static void report() {
        enabled = false;
        counts.entrySet().stream().sorted(Comparator.comparingLong(
            (java.util.Map.Entry<Key, LongAdder> e) -> e.getValue().sum()).reversed())
            .forEach(e -> RLClones.LOGGER.info("PACKET-AUDIT type={} owner={} count={}",
                e.getKey().packet().getName(), e.getKey().hasOwner(), e.getValue().sum()));
        sites.entrySet().stream().sorted(Comparator.comparingLong(
            (java.util.Map.Entry<Site, LongAdder> e) -> e.getValue().sum()).reversed())
            .limit(100).forEach(e -> RLClones.LOGGER.info("PACKET-SITE type={} owner={} samples={} caller={}",
                e.getKey().key().packet().getName(), e.getKey().key().hasOwner(),
                e.getValue().sum(), e.getKey().caller()));
        RLClones.LOGGER.info("PACKET-AUDIT-END");
    }
}
"""

def replace_once(path, old, new):
    src = path.read_text(encoding="utf-8")
    if src.count(old) != 1:
        raise RuntimeError(f"Unexpected anchor in {path}: {old!r}")
    path.write_text(src.replace(old, new, 1), encoding="utf-8")

def instrument(work):
    original_instrument(work)
    folder = work / "src/main/java/com/rlclones/clone"
    (folder / "PacketAudit.java").write_text(PROBE, encoding="utf-8")
    replace_once(folder / "CloneConnection.java",
        "        ClonePlayer ears = owner;",
        "        ClonePlayer ears = owner;\n        PacketAudit.record(packet, ears != null);")
    path = work / pop.SOURCE
    anchor = "            if (tick[0] > 400 && tick[0] % 20 == 0) {"
    replace_once(path, anchor, "            if (tick[0] == 400) com.rlclones.clone.PacketAudit.reset();\n" + anchor)
    anchor = '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());'
    replace_once(path, anchor, "                    com.rlclones.clone.PacketAudit.report();\n" + anchor)

COUNTS = re.compile(r"PACKET-AUDIT type=(\S+) owner=(true|false) count=(\d+)")
SITES = re.compile(r"PACKET-SITE type=(\S+) owner=(true|false) samples=(\d+) caller=([^\r\n]*)")

def summarize(log):
    if log.count("PACKET-AUDIT-END") != 1:
        raise RuntimeError("Expected exactly one completed packet audit")
    counts = [dict(packet=t, owner=o == "true", count=int(n)) for t, o, n in COUNTS.findall(log)]
    if not counts or len({(r["packet"], r["owner"]) for r in counts}) != len(counts):
        raise RuntimeError("Missing or duplicate packet counts")
    total = sum(r["count"] for r in counts)
    sites = [dict(packet=t, owner=o == "true", samples=int(n), caller=c) for t,o,n,c in SITES.findall(log)]
    sound = sum(r["count"] for r in counts if r["owner"] and
        r["packet"].rsplit(".", 1)[-1] in ("ClientboundSoundPacket", "ClientboundSoundEntityPacket"))
    return dict(total=total, sound_packet_attempts=sound,
        counts=sorted(counts, key=lambda r: -r["count"]), sampled_callers=sites,
        note="Counts are calls to CloneConnection, not network bytes or allocations. Sampled stacks are approximate. Sound attempts are not proof of AI perception. Instrumented timings are not release performance.")

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision", required=True)
    p.add_argument("--count", type=int, choices=[300, 400], required=True)
    p.add_argument("--output", type=Path, required=True)
    a = p.parse_args()
    repo = Path(pop.git(Path.cwd(), "rev-parse", "--show-toplevel"))
    sha = pop.git(repo, "rev-parse", "--verify", a.revision + "^{commit}")
    pop.instrument = instrument
    output = a.output.resolve()
    result = pop.run_one(repo, sha, output, a.count, 2400, "rlclones", 7200)
    log = (output / "latest.log").read_text(encoding="utf-8", errors="replace")
    report = dict(population=result, packets=summarize(log))
    (output / "packet-audit.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))

if __name__ == "__main__":
    main()
