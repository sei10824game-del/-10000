package com.rlclones.ai.util;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;
class ViewKernelTest {
    private static boolean original(double dx,double dy,double dz,double radius,double dist,float yaw,float pitch,double hf,double vf) {
        double horiz=Math.sqrt(dx*dx+dz*dz);
        float yawTo=(float)Math.toDegrees(Mth.atan2(dz,dx))-90.0F;
        float pitchTo=(float)-Math.toDegrees(Mth.atan2(dy,horiz));
        double slack=Math.toDegrees(Math.atan2(radius,Math.max(0.2,dist)));
        return Mth.degreesDifferenceAbs(yaw,yawTo)<=hf+slack && Math.abs(pitchTo-pitch)<=vf+slack;
    }
    @Test void exactScalarReferenceAcrossSightAngles() {
        Random r=new Random(10824);
        for(int i=0;i<100000;i++){
            double x=r.nextDouble()*512-256,y=r.nextDouble()*512-256,z=r.nextDouble()*512-256;
            if(i%100==0){x=0;y=0;z=0;}
            double radius=r.nextDouble()*10,dist=Math.sqrt(x*x+y*y+z*z);
            float yaw=r.nextFloat()*720-360,pitch=r.nextFloat()*180-90;
            double hf=15+r.nextDouble()*75,vf=15+r.nextDouble()*40;
            assertEquals(original(x,y,z,radius,dist,yaw,pitch,hf,vf),ViewKernel.inFov(x,y,z,radius,dist,yaw,pitch,hf,vf));
        }
    }

    @Test void earlyRejectionAndBatchesMatchReferenceBitForBit() {
        Random r=new Random(10824);
        var batch=new ViewKernel.Batch();
        double[] special={Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-0.0,0.0,0.2,1,100};
        for(int n=0;n<10000;n++){
            int size=n%17,expected=0;
            for(int i=0;i<size;i++){
                double x=r.nextDouble()*512-256,y=r.nextDouble()*512-256,z=r.nextDouble()*512-256;
                double radius=r.nextDouble()*10,dist=Math.sqrt(x*x+y*y+z*z);
                float yaw=r.nextFloat()*720-360,pitch=r.nextFloat()*180-90;
                double hf=15+r.nextDouble()*75,vf=15+r.nextDouble()*40;
                if(n%7==0)x=special[r.nextInt(special.length)];
                if(n%11==0)dist=special[r.nextInt(special.length)];
                if(n%13==0)yaw=(float)special[r.nextInt(special.length)];
                boolean ref=original(x,y,z,radius,dist,yaw,pitch,hf,vf);
                assertEquals(ref,ViewKernel.inFovEarly(x,y,z,radius,dist,yaw,pitch,hf,vf));
                batch.add(x,y,z,radius,dist,yaw,pitch,hf,vf);
                if(ref)expected|=1<<i;
            }
            assertEquals(size,batch.size());
            assertEquals(expected,batch.visibleMask());
            batch.clear();
            assertEquals(0,batch.visibleMask());
        }
    }

    @Test void parallelAndSerialLargeBatchesMatchOriginal(){
        Random r=new Random(10824);
        var batch=new ViewKernel.Batch(1024);
        boolean[] expected=new boolean[1024],serial=new boolean[1024],parallel=new boolean[1024];
        for(int n=0;n<128;n++){
            int count=switch(n%6){case 0->0;case 1->255;case 2->256;case 3->257;case 4->1024;default->r.nextInt(1025);};
            for(int k=0;k<count;k++){
                double x=r.nextDouble()*512-256,y=r.nextDouble()*512-256,z=r.nextDouble()*512-256;
                double radius=r.nextDouble()*8,dist=Math.sqrt(x*x+y*y+z*z);
                float yaw=r.nextFloat()*720-360,pitch=r.nextFloat()*180-90;
                if(k%97==0)x=Double.NaN;
                expected[k]=original(x,y,z,radius,dist,yaw,pitch,51,35);
                batch.add(x,y,z,radius,dist,yaw,pitch,51,35);
            }
            batch.fillVisible(serial,false);batch.fillVisible(parallel,true);
            for(int k=0;k<count;k++){
                assertEquals(expected[k],serial[k]);assertEquals(expected[k],parallel[k]);
            }
            batch.clear();
        }
    }
}
