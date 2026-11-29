package com.rlclones.ai.util;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedClipTest {
    @Test void matchesDirectOrderedOffsetsAfterEdits(){
        Random r=new Random(10824);
        for(int density:new int[]{1,2,8,64,4097}){
            BitSet bits=new BitSet(4096);
            for(int i=0;i<4096;i++)if(r.nextInt(density)==0)bits.set(i);
            SharedClip cache=new SharedClip();
            for(int t=0;t<1000;t++){
                int p=r.nextInt(4096);bits.flip(p);cache.changed(p);
                for(int k=0;k<4;k++){
                    int lx=r.nextInt(16),hx=lx+r.nextInt(16-lx),lz=r.nextInt(16),hz=lz+r.nextInt(16-lz),ly=r.nextInt(16),hy=ly+r.nextInt(16-ly);
                    int[] expected=bits.stream().filter(v->(v&15)>=lx&&(v&15)<=hx&&((v>>4)&15)>=lz&&((v>>4)&15)<=hz&&(v>>8)>=ly&&(v>>8)<=hy).toArray();
                    for(int j=0;j<5;j++){
                        int[] actual=cache.lookup(bits,lx,hx,lz,hz,ly,hy);
                        if(actual!=null){assertTrue(actual.length<=SharedClip.LIMIT);assertArrayEquals(expected,actual);}
                        else{
                            int[] direct=new int[4096];int n=0;
                            for(int v=SectionBits.nextClipped(bits,0,lx,hx,lz,hz,ly,hy);v>=0;v=SectionBits.nextClipped(bits,v+1,lx,hx,lz,hz,ly,hy))direct[n++]=v;
                            assertArrayEquals(expected,Arrays.copyOf(direct,n));
                        }
                    }
                }
            }
        }
    }
    @Test void invalidatesOnlyIntersectingChanges(){
        BitSet bits=new BitSet(4096);bits.set(0);SharedClip c=new SharedClip();
        assertNull(c.lookup(bits,0,1,0,1,0,1));
        int[] before=c.lookup(bits,0,1,0,1,0,1);
        assertArrayEquals(new int[]{0},before);
        bits.set(4095);c.changed(4095);
        assertSame(before,c.lookup(bits,0,1,0,1,0,1));
        bits.set(1);c.changed(1);
        assertArrayEquals(new int[]{0,1},c.lookup(bits,0,1,0,1,0,1));
    }
}
