package com.rlclones.ai.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Conservative fast path for VISUAL/NONE rays, with no result cache.
 * Only ordinary all-air sections qualify. Everything else uses the vanilla clip. */
public final class AirRay {
    private AirRay(){}
    private static boolean finite(Vec3 p){
        return Double.isFinite(p.x)&&Double.isFinite(p.y)&&Double.isFinite(p.z);
    }
    public static boolean definitelyClear(Level level,Vec3 from,Vec3 to){
        if(!(level instanceof ServerLevel)||!finite(from)||!finite(to))return false;
        // Vanilla traversal extends endpoints slightly. Stay strictly inside the
        // checked section even after that extension; fall back for edge rays.
        double margin=1e-5;
        double minX=Math.min(from.x,to.x)-margin,maxX=Math.max(from.x,to.x)+margin;
        double minY=Math.min(from.y,to.y)-margin,maxY=Math.max(from.y,to.y)+margin;
        double minZ=Math.min(from.z,to.z)-margin,maxZ=Math.max(from.z,to.z)+margin;
        if(minX < -30000000||maxX>30000000||minZ < -30000000||maxZ>30000000
                ||minY<level.getMinBuildHeight()||maxY>=level.getMaxBuildHeight())return false;
        int x=((int)Math.floor(minX))>>4,y=((int)Math.floor(minY))>>4,z=((int)Math.floor(minZ))>>4;
        if(x!=((int)Math.floor(maxX)>>4)||y!=((int)Math.floor(maxY)>>4)||z!=((int)Math.floor(maxZ)>>4))return false;
        if(!(level.getChunk(x,z,ChunkStatus.FULL,false) instanceof LevelChunk chunk))return false;
        return chunk.getSection(chunk.getSectionIndex(y<<4)).hasOnlyAir();
    }
}
