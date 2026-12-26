package com.rlclones.gametest;

import com.rlclones.RLClones;

import java.lang.management.ManagementFactory;

/** What a server tick costs during the soak: wall time, CPU time and allocation of the server thread, logged every {@link #WINDOW} ticks. */
final class SoakProbe {
    private static final int WINDOW = 400;
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private long wall, cpu, bytes, last;
    /** CPU nanoseconds and number of each tick of the window: the slowest ones are the hitches a player feels. */
    private final long[][] each = new long[WINDOW][];

    void tick(int tick, int clones) {
        long at = THREADS.getCurrentThreadCpuTime();
        each[tick % WINDOW] = new long[]{last == 0 || tick % 200 < 4 ? 0 : at - last, tick}; // (every 200 ticks the soak itself has work to do)
        last = at;
        if (tick % WINDOW != 0) {
            return;
        }
        long w = System.nanoTime(), c = THREADS.getCurrentThreadCpuTime(), b = THREADS.getThreadAllocatedBytes(Thread.currentThread().getId());
        if (wall != 0) {
            RLClones.LOGGER.info("SOAK-TICK t={} clones={} wallMs={} cpuMs={} allocKB={} p95Ms={} chunks={} worst={}", tick, clones, round((w - wall) / 1e6 / WINDOW), round((c - cpu) / 1e6 / WINDOW), (b - bytes) / 1024 / WINDOW, round(slowest(WINDOW / 20)[0] / 1e6),
                    net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().overworld().getChunkSource().getLoadedChunksCount(),
                    java.util.stream.IntStream.range(0, 6).mapToObj(i -> slowest(i)[1] + ":" + Math.round(slowest(i)[0] / 1e6)).toList());
        }
        wall = w;
        cpu = c;
        bytes = b;
    }

    /** The tick with {@code n} slower ones. */
    private long[] slowest(int n) {
        return java.util.Arrays.stream(each).sorted((a, b) -> Long.compare(b[0], a[0])).skip(n).findFirst().orElseThrow();
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private record Stood(net.minecraft.core.BlockPos at, int since, java.util.Set<Object> told) {
    }

    private static final java.util.Map<String, Stood> STOOD = new java.util.HashMap<>();
    private static final java.util.Map<String, Integer> STOOD_TICKS = new java.util.TreeMap<>();

    /** Every 200 ticks per clone: one that has not left a spot of 5 blocks for 2 minutes is logged once, with all that says why. */
    static void stood(com.rlclones.clone.ClonePlayer c, int tick) {
        String name = c.getGameProfile().getName();
        var cc = c.controller();
        net.minecraft.core.BlockPos at = c.blockPosition();
        Stood s = STOOD.get(name);
        if (s == null || !s.at.closerThan(at, 5.0) || tick < s.since) {
            STOOD.put(name, new Stood(at, tick, new java.util.HashSet<>()));
            return;
        }
        if (tick - s.since < 2400) {
            return;
        }
        STOOD_TICKS.merge(cc.option() == null ? cc.idleWhy : cc.option().name(), 200, Integer::sum);
        if (!s.told.add(cc.option() == null ? cc.idleWhy : cc.option())) {
            return;
        }
        com.rlclones.RLClones.LOGGER.info("SOAK-STOOD t={} {} at {} opt={} idle={} esc={} | craft {} | trip {} | motor {} | mine {}\n{}", tick, name, at.toShortString(), cc.option(), cc.idleWhy, cc.escapeStarts,
                cc.crafting().debug(), cc.expedition().debug(), cc.motor().debug(), cc.motor().mineDebug, around(c, at));
    }

    static void stoodSummary() {
        com.rlclones.RLClones.LOGGER.info("SOAK-STOODTICKS (ticks spent on one spot beyond two minutes) {}", STOOD_TICKS);
        STOOD.clear();
        STOOD_TICKS.clear();
    }

    /** The blocks about a spot, a layer a line block from two above to two below: # full, . air, ~ water, ! lava, - anything else with a shape, , without. */
    private static String around(com.rlclones.clone.ClonePlayer c, net.minecraft.core.BlockPos at) {
        StringBuilder b = new StringBuilder();
        for (int dz = -5; dz <= 5; dz++) {
            for (int dy = 3; dy >= -2; dy--) {
                for (int dx = -5; dx <= 5; dx++) {
                    var p = at.offset(dx, dy, dz);
                    var st = c.level().getBlockState(p);
                    b.append(dx == 0 && dz == 0 && dy >= 0 && dy <= 1 ? '@' : !st.getFluidState().isEmpty() ? st.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) ? '!' : '~' : st.isAir() ? '.'
                            : st.isSolidRender(c.level(), p) ? '#' : st.getCollisionShape(c.level(), p).isEmpty() ? ',' : '-');
                }
                b.append(' ');
            }
            b.append('\n');
        }
        return b.toString();
    }
}
