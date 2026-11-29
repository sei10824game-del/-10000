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
}
