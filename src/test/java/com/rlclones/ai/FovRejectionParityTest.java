package com.rlclones.ai;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class FovRejectionParityTest {
    private static boolean reference(Vec3 eye, Vec3 point, double radius, double dist,
                                     float yaw, float pitch, double hf, double vf) {
        double dx=point.x-eye.x, dy=point.y-eye.y, dz=point.z-eye.z;
        double horiz=Math.sqrt(dx*dx+dz*dz);
        float yawTo=(float)Math.toDegrees(Mth.atan2(dz,dx))-90.0F;
        float pitchTo=(float)-Math.toDegrees(Mth.atan2(dy,horiz));
        double slack=Math.toDegrees(Math.atan2(radius,Math.max(.2,dist)));
        float yawDiff=Mth.degreesDifferenceAbs(yaw,yawTo);
        float pitchDiff=Math.abs(pitchTo-pitch);
        return yawDiff<=hf+slack && pitchDiff<=vf+slack;
    }
    @Test void exactDistanceAndFovIncludingBoundaries() {
        Random r=new Random(10824);
        for(int i=0;i<200000;i++) {
            Vec3 eye=new Vec3(r.nextDouble()*60000000-30000000,r.nextDouble()*384-64,r.nextDouble()*60000000-30000000);
            Vec3 point= i%17==0 ? eye : eye.add(r.nextDouble()*256-128,r.nextDouble()*256-128,r.nextDouble()*256-128);
            double d=eye.distanceTo(point), actual=Math.sqrt(point.distanceToSqr(eye));
            assertEquals(Double.doubleToRawLongBits(d),Double.doubleToRawLongBits(actual),"distance bits");
            double radius=r.nextDouble()*5;
            float yaw=r.nextFloat()*720-360,pitch=r.nextFloat()*180-90;
            double hf=r.nextDouble()*180,vf=r.nextDouble()*90;
            if(i%7==0) {
                double dx=point.x-eye.x,dz=point.z-eye.z;
                float yawTo=(float)Math.toDegrees(Mth.atan2(dz,dx))-90.0F;
                double slack=Math.toDegrees(Math.atan2(radius,Math.max(.2,d)));
                hf=Mth.degreesDifferenceAbs(yaw,yawTo)-slack;
                if(i%3==0) hf=Math.nextUp(hf);
                if(i%3==1) hf=Math.nextDown(hf);
            }
            assertEquals(reference(eye,point,radius,d,yaw,pitch,hf,vf),
                    Perception.inFovAngles(eye,point,radius,actual,yaw,pitch,hf,vf));
        }
    }
}
