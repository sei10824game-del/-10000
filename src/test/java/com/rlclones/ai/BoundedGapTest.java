package com.rlclones.ai;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class BoundedGapTest {
    @Test void comparesExactlyAcrossCombatThresholds(){
        var r=new Random(10824);
        var a=new AABB(-0.3,0,-0.3,0.3,1.8,0.3);
        for(int i=0;i<100000;i++){
            double limit=i%2==0?6:r.nextDouble()*10;
            double x=i%3==0?0.3+limit:r.nextDouble()*64-32;
            if(i%11==0)x=Math.nextDown(x);
            if(i%13==0)x=Math.nextUp(x);
            double y=i%3==0?0:r.nextDouble()*64-32,z=i%3==0?0:r.nextDouble()*64-32;
            var b=new AABB(x,y,z,x+.6,y+1.8,z+.6);
            double old=com.rlclones.ai.util.GapKernel.gap(a,b),fresh=com.rlclones.ai.util.GapKernel.boundedGap(a,b,limit);
            assertEquals(old<limit,fresh<limit);
            assertEquals(old<=limit,fresh<=limit);
            if(old<=limit)assertEquals(Double.doubleToRawLongBits(old),Double.doubleToRawLongBits(fresh));
        }
    }
}
