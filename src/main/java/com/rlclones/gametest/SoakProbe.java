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
}
