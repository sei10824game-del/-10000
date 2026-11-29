package com.rlclones.ai.util;

import java.util.BitSet;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SectionBitsTest {
    @Test void randomizedClippedTraversalMatchesReference(){
        Random r=new Random(10824);
        for(int i=0;i<20000;i++){
            BitSet bits=new BitSet(4096);
            int density=i%6;
            for(int p=0;p<4096;p++)
                if(density==5||density!=0&&r.nextInt(1<<(5-density))==0)bits.set(p);
            int lx=r.nextInt(16),hx=lx+r.nextInt(16-lx);
            int lz=r.nextInt(16),hz=lz+r.nextInt(16-lz);
            int ly=r.nextInt(16),hy=ly+r.nextInt(16-ly);
            int actual=SectionBits.nextClipped(bits,0,lx,hx,lz,hz,ly,hy);
            for(int p=bits.nextSetBit(0);p>=0;p=bits.nextSetBit(p+1)){
                int x=p&15,z=(p>>4)&15,y=p>>8;
                if(x<lx||x>hx||z<lz||z>hz||y<ly||y>hy)continue;
                assertEquals(p,actual);
                actual=SectionBits.nextClipped(bits,actual+1,lx,hx,lz,hz,ly,hy);
            }
            assertEquals(-1,actual);
        }
    }
}
