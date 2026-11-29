package com.rlclones.ai.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Conservative fast path for VISUAL/NONE rays. No cached visibility or observer-specific shapes. */
public final class AirRay {
    private AirRay(){}
    private static boolean finite(Vec3 p){
        return Double.isFinite(p.x)&&Double.isFinite(p.y)&&Double.isFinite(p.z);
    }
    public static boolean definitelyClear(Level level,Vec3 from,Vec3 to){
        if(!(level instanceof ServerLevel)||!finite(from)||!finite(to))return false;
        // Bound the entire endpoint-expanded cuboid, not just the centerline.
        double span=Math.max(Math.abs(from.x-to.x),Math.max(Math.abs(from.y-to.y),Math.abs(from.z-to.z)));
        if(span>128)return false;
        double margin=1e-4+span*1e-6;
        double minX=Math.min(from.x,to.x)-margin,maxX=Math.max(from.x,to.x)+margin;
        double minY=Math.min(from.y,to.y)-margin,maxY=Math.max(from.y,to.y)+margin;
        double minZ=Math.min(from.z,to.z)-margin,maxZ=Math.max(from.z,to.z)+margin;
        if(minX < -30000000||maxX>30000000||minZ < -30000000||maxZ>30000000
                ||minY<level.getMinBuildHeight()||maxY>=level.getMaxBuildHeight())return false;
        int x=((int)Math.floor(minX))>>4,y=((int)Math.floor(minY))>>4,z=((int)Math.floor(minZ))>>4;
        int hx=((int)Math.floor(maxX))>>4,hy=((int)Math.floor(maxY))>>4,hz=((int)Math.floor(maxZ))>>4;
        if((hx-x+1)*(hy-y+1)*(hz-z+1)>4)return false;
        // A single loaded chunk lookup per column. Any missing or non-air section falls back.
        for(int sx=x;sx<=hx;sx++)for(int sz=z;sz<=hz;sz++){
            if(!(level.getChunk(sx,sz,ChunkStatus.FULL,false) instanceof LevelChunk chunk))return false;
            for(int sy=y;sy<=hy;sy++)
                if(!chunk.getSection(chunk.getSectionIndex(sy<<4)).hasOnlyAir())return false;
        }
        return true;
    }
}
