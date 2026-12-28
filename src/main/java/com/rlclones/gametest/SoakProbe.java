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

    private static final class Hops {
        net.minecraft.world.phys.Vec3 at;
        int since, hops;
        double far;
        boolean stood;
        final StringBuilder way = new StringBuilder();
    }

    private static final java.util.Map<String, Hops> HOPS = new java.util.HashMap<>();
    private static final java.util.Map<String, Integer> HOPPED = new java.util.TreeMap<>();
    private static final java.util.Set<String> HOP_TOLD = new java.util.HashSet<>();

    /** Every tick per clone: five hops and more in five seconds and not a block further, dry on the ground: a step it does not get up. */
    static void hops(com.rlclones.clone.ClonePlayer c, int tick) {
        String name = c.getGameProfile().getName();
        Hops s = HOPS.get(name);
        if (s == null || tick - s.since >= 100 || c.isInWater() || c.onClimbable()) {
            var cc = c.controller();
            if (s != null && tick - s.since == 100 && s.hops >= 5 && s.far < 0.9 && Math.abs(c.getY() - s.at.y) < 1.9 /* (not one that builds itself up) */ && !c.isInWater() && !c.onClimbable()) {
                String why = cc.option() + "/" + cc.idleWhy;
                HOPPED.merge(why, 100, Integer::sum);
                if (HOP_TOLD.add(name + why + c.blockPosition())) {
                    com.rlclones.RLClones.LOGGER.info("SOAK-HOPS t={} {} at {} hops={} far={} opt={} yaw={} sneak={} brakes={} edge={} | motor {} | esc={} stairs={} | {}\n{}", tick, name, c.position(), s.hops, round(s.far), why, (int) c.getYRot(),
                            c.isShiftKeyDown(), cc.motor().hazardBrakes, cc.motor().edgeSneaks, cc.motor().debug(), cc.escapeStarts, cc.stairs().debug, cc.stairs().recent, around(c, c.blockPosition()) + "\nWAY " + s.way);
                }
            }
            s = new Hops();
            s.at = c.position();
            s.since = tick;
            HOPS.put(name, s);
        }
        s.far = Math.max(s.far, com.rlclones.ai.Motor.horizontalDistance(c.position(), s.at));
        if (s.stood && !c.onGround() && c.getDeltaMovement().y > 0.2) {
            s.hops++;
        }
        s.stood = c.onGround();
        if ((tick - s.since) % 5 == 0) {
            s.way.append(String.format(java.util.Locale.ROOT, " %.2f,%.2f,%.2f%s%s[%s]", c.getX() % 100, c.getY(), c.getZ() % 100, c.onGround() ? "g" : "", c.horizontalCollision ? "w" : "", c.controller().motor().mineDebug));
        }
    }

    static void stoodSummary() {
        com.rlclones.RLClones.LOGGER.info("SOAK-HOPPEDTICKS (ticks spent hopping on the spot) {}", HOPPED);
        HOPS.clear();
        HOPPED.clear();
        HOP_TOLD.clear();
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
