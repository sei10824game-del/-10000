package com.rlclones.ai.util;

import java.util.BitSet;

/** Exact clipped enumeration of a 16^3 section, encoded as x | z<<4 | y<<8. */
final class SectionBits {
    private SectionBits(){}
    /** Returns the next set bit inside the inclusive cuboid, or -1. */
    static int nextClipped(BitSet bits,int from,int lx,int hx,int lz,int hz,int ly,int hy){
        int start=(ly<<8)|(lz<<4)|lx;
        int end=(hy<<8)|(hz<<4)|hx;
        int p=bits.nextSetBit(Math.max(start,from));
        while(p>=0&&p<=end){
            int x=p&15,z=(p>>4)&15;
            int next;
            if(z<lz)next=(p&~255)+(lz<<4)+lx;
            else if(z>hz)next=(p&~255)+256+(lz<<4)+lx;
            else if(x<lx)next=(p&~15)+lx;
            else if(x>hx)next=(p&~15)+16+lx;
            else return p;
            p=bits.nextSetBit(next);
        }
        return -1;
    }
}
