package com.rlclones.ai;

import java.util.Random;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisionAnglesTest {
    private static boolean previous(double dx, double dy, double dz, double radius, double dist,
                                    float yaw, float pitch, double hf, double vf) {
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yawTo = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
        float pitchTo = (float) -Math.toDegrees(Mth.atan2(dy, horiz));
        double slack = Math.toDegrees(Math.atan2(radius, Math.max(0.2, dist)));
        float yawDiff = Mth.degreesDifferenceAbs(yaw, yawTo);
        float pitchDiff = Math.abs(pitchTo - pitch);
        return yawDiff <= hf + slack && pitchDiff <= vf + slack;
    }

    @Test void horizontalEarlyExitMatchesOriginalAtRandomAndExactBoundaries() {
        Random r = new Random(10824);
        for (int i = 0; i < 100000; i++) {
            double dx = r.nextDouble() * 256 - 128;
            double dy = r.nextDouble() * 256 - 128;
            double dz = r.nextDouble() * 256 - 128;
            if (i % 17 == 0) { dx = 0; dz = -0.0; }
            double radius = r.nextDouble() * 8;
            double dist = Math.sqrt(dx*dx + dy*dy + dz*dz);
            float yaw = r.nextFloat() * 720 - 360;
            float pitch = r.nextFloat() * 180 - 90;
            double hf = r.nextDouble() * 180;
            double vf = r.nextDouble() * 90;
            double slack = Math.toDegrees(Math.atan2(radius, Math.max(0.2, dist)));
            float yawTo = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
            if (i % 3 == 0) {
                hf = Mth.degreesDifferenceAbs(yaw, yawTo) - slack;
                if (i % 9 == 3) hf = Math.nextDown(hf);
                if (i % 9 == 6) hf = Math.nextUp(hf);
            }
            assertEquals(previous(dx,dy,dz,radius,dist,yaw,pitch,hf,vf),
                    Perception.inFovAngles(dx,dy,dz,radius,dist,yaw,pitch,hf,vf), "case " + i);
        }
        assertFalse(Perception.inFovAngles(1,0,0,1,1,0,0,Double.NaN,90));
        assertFalse(Perception.inFovAngles(1,0,0,1,1,0,0,180,Double.NaN));
    }
}
