package com.rlclones.ai.util;

import java.util.Arrays;
import java.util.BitSet;

/** One bounded, second-hit clip per target/section. Caller holds the terrain cache monitor. */
final class SharedClip {
    static final int LIMIT=64;
    private static final int[] EMPTY=new int[0];
    private int last,cached;
    private int[] offsets;

    /** Null means direct enumeration. Returned arrays are internal, read-only and ordered. */
    int[] lookup(BitSet bits,int lx,int hx,int lz,int hz,int ly,int hy){
        int key=1+(lx|(hx<<4)|(lz<<8)|(hz<<12)|(ly<<16)|(hy<<20));
        if(key==cached)return offsets;
        if(key!=last){last=key;return null;}
        int[] a=EMPTY;
        int n=0;
        for(int p=SectionBits.nextClipped(bits,0,lx,hx,lz,hz,ly,hy);p>=0;
                p=SectionBits.nextClipped(bits,p+1,lx,hx,lz,hz,ly,hy)){
            if(n==LIMIT){cached=key;offsets=null;return null;}
            if(n==a.length)a=Arrays.copyOf(a,n==0?8:Math.min(LIMIT,n*2));
            a[n++]=p;
        }
        offsets=n==a.length?a:Arrays.copyOf(a,n);
        cached=key;
        return offsets;
    }

    void changed(int p){
        if(cached==0)return;
        int k=cached-1,x=p&15,z=(p>>4)&15,y=p>>8;
        if(x>=(k&15)&&x<=((k>>4)&15)&&z>=((k>>8)&15)&&z<=((k>>12)&15)
                &&y>=((k>>16)&15)&&y<=((k>>20)&15)){
            cached=0;offsets=null;
        }
    }
}
