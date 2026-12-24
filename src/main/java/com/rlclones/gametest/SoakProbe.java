package com.rlclones.gametest;

import com.rlclones.RLClones;

import java.lang.management.ManagementFactory;

/** What a server tick costs during the soak: wall time, CPU time and allocation of the server thread, logged every {@link #WINDOW} ticks. */
final class SoakProbe {
    private static final int WINDOW = 400;
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private long wall, cpu, bytes;

    void tick(int tick, int clones) {
        if (tick % WINDOW != 0) {
            return;
        }
        long w = System.nanoTime(), c = THREADS.getCurrentThreadCpuTime(), b = THREADS.getThreadAllocatedBytes(Thread.currentThread().getId());
        if (wall != 0) {
            RLClones.LOGGER.info("SOAK-TICK t={} clones={} wallMs={} cpuMs={} allocKB={}", tick, clones, round((w - wall) / 1e6 / WINDOW), round((c - cpu) / 1e6 / WINDOW), (b - bytes) / 1024 / WINDOW);
        }
        wall = w;
        cpu = c;
        bytes = b;
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
