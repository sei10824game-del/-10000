package com.rlclones.ai.util;

import net.minecraft.util.Mth;

/** Scalar reference kernel for future batched or vectorized sight calculations.
 * No world references, allocation, entity knowledge, RNG or scheduling. */
public final class ViewKernel {
    private ViewKernel() {}
    public static boolean inFov(double dx,double dy,double dz,double radius,double dist,
                                float headYaw,float pitch,double hf,double vf) {
        double horiz=Math.sqrt(dx*dx+dz*dz);
        float yawTo=(float)Math.toDegrees(Mth.atan2(dz,dx))-90.0F;
        float pitchTo=(float)-Math.toDegrees(Mth.atan2(dy,horiz));
        double slack=Math.toDegrees(Math.atan2(radius,Math.max(0.2,dist)));
        float yawDiff=Mth.degreesDifferenceAbs(headYaw,yawTo);
        float pitchDiff=Math.abs(pitchTo-pitch);
        return yawDiff<=hf+slack && pitchDiff<=vf+slack;
    }
}
