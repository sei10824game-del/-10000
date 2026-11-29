package com.rlclones.ai.util;

import net.minecraft.world.phys.AABB;

/** Pure geometry without game registry initialization. */
public final class GapKernel {
    private GapKernel(){}
    public static double gap(AABB a, AABB b) {
        double dx = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double dy = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double dz = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Exact gap for potentially qualifying candidates; infinity for provably distant ones.
     * The margin avoids changing comparisons at floating-point boundaries. */
    public static double boundedGap(AABB a,AABB b,double limit){
        if(!(limit>=0&&limit<=128))return gap(a,b);
        double margin=limit+1e-7;
        double dx=Math.max(0,Math.max(a.minX-b.maxX,b.minX-a.maxX));
        if(dx>margin)return Double.POSITIVE_INFINITY;
        double dy=Math.max(0,Math.max(a.minY-b.maxY,b.minY-a.maxY));
        if(dy>margin)return Double.POSITIVE_INFINITY;
        double dz=Math.max(0,Math.max(a.minZ-b.maxZ,b.minZ-a.maxZ));
        if(dz>margin)return Double.POSITIVE_INFINITY;
        return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }

}
