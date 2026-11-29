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
        private final int capacity;
        private final double[] dx,dy,dz,radii,distances,horizontal,vertical;
        private final float[] yaw,pitch;
        public Batch(){this(CAPACITY);}
        public Batch(int capacity){
            if(capacity<1||capacity>4096)throw new IllegalArgumentException("capacity");
            this.capacity=capacity;
            dx=new double[capacity];dy=new double[capacity];dz=new double[capacity];
            radii=new double[capacity];distances=new double[capacity];
            horizontal=new double[capacity];vertical=new double[capacity];
            yaw=new float[capacity];pitch=new float[capacity];
        }
        public int capacity(){return capacity;}
        private int size;
        public int size(){return size;}
        public void add(double x,double y,double z,double radius,double distance,float head,float tilt,double hf,double vf) {
            if(size==capacity)throw new IllegalStateException("batch full");
            int i=size++;
            dx[i]=x;dy[i]=y;dz[i]=z;radii[i]=radius;distances[i]=distance;
            yaw[i]=head;pitch[i]=tilt;horizontal[i]=hf;vertical[i]=vf;
        }
        /** Bit i indicates the same boolean decision as the scalar reference at entry i. */
        public int visibleMask() {
            if(size>32)throw new IllegalStateException("use fillVisible for large batches");
            int mask=0;
            for(int i=0;i<size;i++)
                if(inFovEarly(dx[i],dy[i],dz[i],radii[i],distances[i],yaw[i],pitch[i],horizontal[i],vertical[i]))
                    mask|=1<<i;
            return mask;
        }
        /** Synchronous CPU backend: workers see only captured primitive data.
         * The caller must not mutate the batch or output until this call returns. */
        public void fillVisible(boolean[] out,boolean parallel) {
            if(out.length<size)throw new IllegalArgumentException("output too short");
            if(parallel&&size>=256&&Workers.POOL.getParallelism()>1)
                Workers.POOL.invoke(new RangeTask(this,out,0,size));
            else fillRange(out,0,size);
        }
        private void fillRange(boolean[] out,int start,int end){
            for(int i=start;i<end;i++)
                out[i]=inFovEarly(dx[i],dy[i],dz[i],radii[i],distances[i],yaw[i],pitch[i],horizontal[i],vertical[i]);
        }
        public void clear(){size=0;}
    }

    private static final class Workers {
        // ForkJoin workers are daemon threads. A dedicated pool avoids contention with the common pool.
        private static final java.util.concurrent.ForkJoinPool POOL=new java.util.concurrent.ForkJoinPool(
            Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()-1)));
    }
    private static final class RangeTask extends java.util.concurrent.RecursiveAction {
        private final Batch batch;
        private final boolean[] out;
        private final int start,end;
        RangeTask(Batch batch,boolean[] out,int start,int end){
            this.batch=batch;this.out=out;this.start=start;this.end=end;
        }
        @Override protected void compute(){
            if(end-start<=128){batch.fillRange(out,start,end);return;}
            int middle=(start+end)>>>1;
            invokeAll(new RangeTask(batch,out,start,middle),new RangeTask(batch,out,middle,end));
        }
    }
}
