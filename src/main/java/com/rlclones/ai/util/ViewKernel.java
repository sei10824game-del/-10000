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

    /** Reject horizontally invisible targets before computing the vertical angle.
     * All surviving candidates use the original floating-point expressions and thresholds. */
    public static boolean inFovEarly(double dx,double dy,double dz,double radius,double dist,
                                     float headYaw,float pitch,double hf,double vf) {
        float yawTo=(float)Math.toDegrees(Mth.atan2(dz,dx))-90.0F;
        double slack=Math.toDegrees(Math.atan2(radius,Math.max(0.2,dist)));
        float yawDiff=Mth.degreesDifferenceAbs(headYaw,yawTo);
        if (!(yawDiff<=hf+slack)) return false;
        double horiz=Math.sqrt(dx*dx+dz*dz);
        float pitchTo=(float)-Math.toDegrees(Mth.atan2(dy,horiz));
        return Math.abs(pitchTo-pitch)<=vf+slack;
    }

    /** Reusable structure-of-arrays workspace, populated and drained in original encounter order.
     * Does not read world state or change simulation order. */
    public static final class Batch {
        public static final int CAPACITY=16;
        private final double[] dx=new double[CAPACITY],dy=new double[CAPACITY],dz=new double[CAPACITY];
        private final double[] radii=new double[CAPACITY],distances=new double[CAPACITY];
        private final double[] horizontal=new double[CAPACITY],vertical=new double[CAPACITY];
        private final float[] yaw=new float[CAPACITY],pitch=new float[CAPACITY];
        private int size;
        public int size(){return size;}
        public void add(double x,double y,double z,double radius,double distance,float head,float tilt,double hf,double vf) {
            if(size==CAPACITY)throw new IllegalStateException("batch full");
            int i=size++;
            dx[i]=x;dy[i]=y;dz[i]=z;radii[i]=radius;distances[i]=distance;
            yaw[i]=head;pitch[i]=tilt;horizontal[i]=hf;vertical[i]=vf;
        }
        /** Bit i indicates the same boolean decision as the scalar reference at entry i. */
        public int visibleMask() {
            int mask=0;
            for(int i=0;i<size;i++)
                if(inFovEarly(dx[i],dy[i],dz[i],radii[i],distances[i],yaw[i],pitch[i],horizontal[i],vertical[i]))
                    mask|=1<<i;
            return mask;
        }
        public void clear(){size=0;}
    }
}
