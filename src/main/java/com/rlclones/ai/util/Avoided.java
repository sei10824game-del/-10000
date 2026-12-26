package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

/** Places one clone could not get to or use: left alone for 15 seconds, twice as long each further time (at most 8 minutes), wherever it stands and whatever is dug about them. */
public final class Avoided {
    private final Map<BlockPos, long[]> places = new HashMap<>();

    public void add(BlockPos p, long now) {
        long[] a = places.computeIfAbsent(p.immutable(), k -> new long[2]);
        a[1] = now + (300L << Math.min(5, a[0]++));
    }

    public boolean contains(BlockPos p, long now) {
        long[] a = places.get(p);
        return a != null && now < a[1];
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder("[");
        places.forEach((p, a) -> out.append(p.toShortString()).append(" x").append(a[0]).append(" till ").append(a[1]).append("; "));
        return out.append(']').toString();
    }
}
