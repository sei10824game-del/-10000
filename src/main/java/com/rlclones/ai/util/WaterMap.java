package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import java.util.function.Predicate;

/** Read-only search-local water samples. Never retain this across world mutations or ticks.
 * Lazy rows of 21 bits avoid re-reading overlapping hydration neighborhoods.
 * Queries outside the captured bounds use the original live traversal. */
public final class WaterMap {
    private static final int WIDTH=21, HEIGHT=5;
    private final int minX,minY,minZ;
    private final Predicate<BlockPos> water;
    private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    private int[] known,wet;
    public WaterMap(BlockPos feet,Predicate<BlockPos> water){
        minX=feet.getX()-10;minY=feet.getY()-2;minZ=feet.getZ()-10;
        this.water=water;
    }
    public boolean near(BlockPos pos){
        int x=pos.getX()-minX,z=pos.getZ()-minZ,y=pos.getY()-minY;
        if(x<4||x>=WIDTH-4||z<4||z>=WIDTH-4||y<0||y>=HEIGHT-1)
            return live(pos,water);
        if(known==null){known=new int[WIDTH*HEIGHT];wet=new int[WIDTH*HEIGHT];}
        int first=x-4,mask=511<<first;
        // If a previously sampled water cell lies in the rectangle, no new reads are needed.
        for(int dz=z-4;dz<=z+4;dz++)
            for(int dy=y;dy<=y+1;dy++)
                if((wet[dz*HEIGHT+dy]&mask)!=0)return true;
        // X-fastest, then Y, then Z, matching BlockPos.betweenClosed.
        for(int dz=z-4;dz<=z+4;dz++)for(int dy=y;dy<=y+1;dy++){
            int row=dz*HEIGHT+dy;
            int missing=mask&~known[row];
            while(missing!=0){
                int dx=Integer.numberOfTrailingZeros(missing),bit=1<<dx;
                boolean found=water.test(cursor.set(minX+dx,minY+dy,minZ+dz));
                known[row]|=bit;
                if(found){wet[row]|=bit;return true;}
                missing&=missing-1;
            }
        }
        return false;
    }
    public static boolean live(BlockPos pos,Predicate<BlockPos> water){
        for(BlockPos p:BlockPos.betweenClosed(pos.offset(-4,0,-4),pos.offset(4,1,4)))
            if(water.test(p))return true;
        return false;
    }
}
