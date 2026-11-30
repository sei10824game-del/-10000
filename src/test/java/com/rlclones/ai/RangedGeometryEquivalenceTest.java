package com.rlclones.ai;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RangedGeometryEquivalenceTest {
    private static void same(AABB b,Vec3 v,int ticks,double m,Vec3 a,Vec3 z){
        AABB old=b.move(v.scale(ticks)).inflate(m);
        assertEquals(old.contains(a)||old.clip(a,z).isPresent(),
                RangedBow.allySegmentHit(b,v.x,v.y,v.z,ticks,m,a,z),
                ()->"box="+b+" v="+v+" ticks="+ticks+" margin="+m+" from="+a+" to="+z);
    }
    @Test void randomGeometryAndBoundaries(){
        Random r=new Random(20261130);
        for(int i=0;i<100000;i++){
            double base=i%5==0?29_999_900:0;
            Vec3 center=new Vec3(base+r.nextDouble()*80-40,r.nextDouble()*60-30,base+r.nextDouble()*80-40);
            AABB b=new AABB(center.x,center.y,center.z,center.x+r.nextDouble()*12,center.y+r.nextDouble()*12,center.z+r.nextDouble()*12);
            Vec3 v=new Vec3(r.nextDouble()*4-2,r.nextDouble()*4-2,r.nextDouble()*4-2);
            int ticks=r.nextInt(11);double m=.35+r.nextDouble()*3.5;
            AABB moved=b.move(v.scale(ticks)).inflate(m);
            Vec3 a=center.add(r.nextDouble()*100-50,r.nextDouble()*100-50,r.nextDouble()*100-50);
            Vec3 z=a.add(r.nextDouble()*8-4,r.nextDouble()*8-4,r.nextDouble()*8-4);
            same(b,v,ticks,m,a,z);
            double e=(i%5-2)*1.0e-7;
            a=new Vec3(moved.minX-2,moved.minY+e,(moved.minZ+moved.maxZ)*.5);
            z=a.add(4,0,0);
            same(b,v,ticks,m,a,z);
            same(b,v,ticks,m,z,a);
        }
    }
}
