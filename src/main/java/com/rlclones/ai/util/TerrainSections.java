package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraftforge.common.Tags;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Geometry only: shared exact target locations, not a clone's discoveries or visibility decisions. */
public final class TerrainSections {
    public enum Target {
        ORE, TABLE, FURNACE, LIT_CAMPFIRE, FARM_PLANTS, FARM_TILLABLE;
        public boolean matches(BlockState s) {
            return switch(this) {
                case ORE -> s.is(Tags.Blocks.ORES);
                case TABLE -> s.is(Blocks.CRAFTING_TABLE);
                case FURNACE -> s.is(Blocks.FURNACE);
                case LIT_CAMPFIRE -> s.getBlock() instanceof CampfireBlock && s.getValue(CampfireBlock.LIT);
                // Index broad block identities; maturity, light and suitability are checked live.
                case FARM_PLANTS -> s.getBlock() instanceof CropBlock || s.getBlock() instanceof FarmBlock
                        || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.MELON) || s.is(Blocks.HAY_BLOCK)
                        || s.is(Blocks.GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.LARGE_FERN);
                case FARM_TILLABLE -> FARM_PLANTS.matches(s) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT)
                        || s.is(Blocks.DIRT_PATH) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.ROOTED_DIRT);
            };
        }
    }
    private static final class Matches {
        final BitSet bits=new BitSet(4096);
        int[] offsets;
        SharedClip sharedClip;
        int[] offsets() {
            if(offsets==null)offsets=bits.stream().toArray();
            return offsets;
        }
        void update(int index,boolean match) {
            if(bits.get(index)!=match){bits.set(index,match);offsets=null;if(sharedClip!=null)sharedClip.changed(index);}
        }
    }
    private static final class Entry {
        long version,epoch;
        final EnumMap<Target,Matches> targets=new EnumMap<>(Target.class);
        Entry(long version,long epoch){this.version=version;this.epoch=epoch;}
    }
    private static final Comparator<BlockPos> ORDER=Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX);
    private static final Map<PalettedContainer<?>,Entry> CACHE=new WeakHashMap<>();
    private static final AtomicLong EPOCH=new AtomicLong();
    private static long builds,hits,pointUpdates,stateReads;
    public record Stats(long builds,long hits,long pointUpdates,long stateReads,int sections) {}
    public static synchronized Stats stats(){return new Stats(builds,hits,pointUpdates,stateReads,CACHE.size());}
    public static long generation(){return EPOCH.get();}
    public static void invalidate(){EPOCH.incrementAndGet();}
    public static synchronized void clear(){CACHE.clear();invalidate();builds=hits=pointUpdates=stateReads=0;}

    /** Called only for watched block palettes. Single-cell changes need no rescan of their section. */
    public static synchronized void changed(PalettedContainer<?> palette,long version,int index,BlockState state) {
        Entry e=CACHE.get(palette);
        if(e==null)return;
        if(e.epoch!=EPOCH.get()||version!=e.version+1){CACHE.remove(palette);return;}
        e.targets.forEach((target,matches)->matches.update(index,target.matches(state)));
        e.version=version;pointUpdates++;
    }
    private static synchronized int[] offsets(LevelChunkSection section,Target target) {
        return matches(section,target).offsets();
    }
    // Called only while holding the TerrainSections monitor.
    private static Matches matches(LevelChunkSection section,Target target) {
        PalettedContainer<BlockState> palette=section.getStates();
        if(!(palette instanceof TerrainVersion tracked))return uncached(section,target);
        long version=tracked.rlclones$terrainVersion(),epoch=EPOCH.get();
        Entry e=CACHE.get(palette);
        if(e==null||e.version!=version||e.epoch!=epoch){
            if(CACHE.size()>=2048){var oldest=CACHE.keySet().iterator();if(oldest.hasNext()){oldest.next();oldest.remove();}}
            e=new Entry(version,epoch);CACHE.put(palette,e);tracked.rlclones$watchTerrain();
        }
        Matches matches=e.targets.get(target);
        if(matches==null){matches=uncached(section,target);e.targets.put(target,matches);builds++;}
        else hits++;
        return matches;
    }
    private static Matches uncached(LevelChunkSection section,Target target) {
        Matches matches=new Matches();
        if(section.maybeHas(target::matches)) {
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
                stateReads++;
                if(target.matches(section.getBlockState(x,y,z)))matches.bits.set(x|(z<<4)|(y<<8));
            }
        }
        return matches;
    }
    /** Same global iteration order as BlockPos.betweenClosed. Never creates chunk tickets or loads chunks. */
    public static List<BlockPos> positions(Level level,BlockPos min,BlockPos max,Target target) {
        return boundedPositions(level,min,max,target,Integer.MAX_VALUE);
    }
    /** Null means the candidate density exceeded the allocation budget. */
    private static List<BlockPos> boundedPositions(Level level,BlockPos min,BlockPos max,Target target,int limit) {
        List<BlockPos> found=new ArrayList<>();
        int lowY=Math.max(min.getY(),level.getMinBuildHeight()),highY=Math.min(max.getY(),level.getMaxBuildHeight()-1);
        if(lowY>highY)return List.of();
        for(int sx=min.getX()>>4;sx<=max.getX()>>4;sx++)for(int sz=min.getZ()>>4;sz<=max.getZ()>>4;sz++) {
            var chunk=level.getChunk(sx,sz,ChunkStatus.FULL,false);
            if(chunk==null)continue;
            for(int sy=lowY>>4;sy<=highY>>4;sy++) {
                var section=chunk.getSection(chunk.getSectionIndex(sy<<4));
                if(section.hasOnlyAir())continue; // match LevelChunk.getBlockState, even during bulk/mod edits
                for(int packed:offsets(section,target)) {
                    int x=(sx<<4)+(packed&15),z=(sz<<4)+((packed>>4)&15),y=(sy<<4)+(packed>>8);
                    if(x>=min.getX()&&x<=max.getX()&&y>=lowY&&y<=highY&&z>=min.getZ()&&z<=max.getZ()){
                        if(found.size()>=limit)return null;
                        found.add(new BlockPos(x,y,z));
                    }
                }
            }
        }
        found.sort(ORDER);
        return found;
    }
    /**
     * Stage only relative traversal ordinals until density is known.
     * No BlockPos is constructed for a rejected dense query. Relative coordinates
     * avoid BlockPos.asLong coordinate truncation; sorting ordinals preserves Z/Y/X.
     */
    private static List<BlockPos> packedBoundedPositions(Level level,BlockPos min,BlockPos max,Target target,int limit,boolean clipped,boolean share) {
        int lowY=Math.max(min.getY(),level.getMinBuildHeight()),highY=Math.min(max.getY(),level.getMaxBuildHeight()-1);
        if(lowY>highY)return List.of();
        long wx=max.getX()-(long)min.getX()+1,hy=highY-(long)lowY+1,dz=max.getZ()-(long)min.getZ()+1;
        final long maxVolume=1L<<20;
        if(wx<=0||hy<=0||dz<=0||wx>maxVolume||hy>maxVolume||dz>maxVolume||wx*hy*dz>maxVolume)
            return boundedPositions(level,min,max,target,limit);
        int width=(int)wx,height=(int)hy;
        OrdinalBuffer buffer=new OrdinalBuffer(limit);
        for(int sx=min.getX()>>4;sx<=max.getX()>>4;sx++)for(int sz=min.getZ()>>4;sz<=max.getZ()>>4;sz++){
            var chunk=level.getChunk(sx,sz,ChunkStatus.FULL,false);
            if(!(chunk instanceof LevelChunk))return null;
            for(int sy=lowY>>4;sy<=highY>>4;sy++){
                var section=chunk.getSection(chunk.getSectionIndex(sy<<4));
                if(section.hasOnlyAir())continue;
                if(clipped){
                    if(!appendClipped(section,target,sx<<4,sy<<4,sz<<4,min,max,lowY,highY,width,height,buffer,share))return null;
                }else for(int packed:offsets(section,target)){
                    int x=(sx<<4)+(packed&15),z=(sz<<4)+((packed>>4)&15),y=(sy<<4)+(packed>>8);
                    if(x<min.getX()||x>max.getX()||y<lowY||y>highY||z<min.getZ()||z>max.getZ())continue;
                    if(!buffer.add(((z-min.getZ())*height+(y-lowY))*width+(x-min.getX())))return null;
                }
            }
        }
        int size=buffer.size;int[] keys=buffer.keys;
        if(size==0)return List.of();
        Arrays.sort(keys,0,size);
        List<BlockPos> found=new ArrayList<>(size);
        for(int i=0;i<size;i++){
            int key=keys[i],row=key/width;
            found.add(new BlockPos(min.getX()+key%width,lowY+row%height,min.getZ()+row/height));
        }
        return found;
    }
    private static final class OrdinalBuffer {
        final int limit; int[] keys; int size;
        OrdinalBuffer(int limit){this.limit=limit;}
        boolean add(int key){
            if(size>=limit)return false;
            if(keys==null)keys=new int[Math.min(8,limit)];
            else if(size==keys.length)keys=Arrays.copyOf(keys,Math.min(limit,keys.length*2));
            keys[size++]=key;
            return true;
        }
    }
    /** Read the versioned bitset under the same monitor as cache updates.
     * No full section offset array is allocated on this path. */
    private static synchronized boolean appendClipped(LevelChunkSection section,Target target,int ox,int oy,int oz,
            BlockPos min,BlockPos max,int lowY,int highY,int width,int height,OrdinalBuffer buffer,boolean share){
        int lx=Math.max(0,min.getX()-ox),hx=Math.min(15,max.getX()-ox);
        int ly=Math.max(0,lowY-oy),hy=Math.min(15,highY-oy);
        int lz=Math.max(0,min.getZ()-oz),hz=Math.min(15,max.getZ()-oz);
        Matches match=matches(section,target);
        BitSet bits=match.bits;
        if(share){
            if(match.sharedClip==null)match.sharedClip=new SharedClip();
            int[] cached=match.sharedClip.lookup(bits,lx,hx,lz,hz,ly,hy);
            if(cached!=null){
                for(int p:cached){
                    int x=ox+(p&15),y=oy+(p>>8),z=oz+((p>>4)&15);
                    if(!buffer.add(((z-min.getZ())*height+(y-lowY))*width+(x-min.getX())))return false;
                }
                return true;
            }
        }
        for(int p=SectionBits.nextClipped(bits,0,lx,hx,lz,hz,ly,hy);p>=0;
                p=SectionBits.nextClipped(bits,p+1,lx,hx,lz,hz,ly,hy)){
            int x=ox+(p&15),y=oy+(p>>8),z=oz+((p>>4)&15);
            if(!buffer.add(((z-min.getZ())*height+(y-lowY))*width+(x-min.getX())))return false;
        }
        return true;
    }
    /** Preserve callers that formerly used live reads if any chunk is not already loaded. */
    public static Iterable<BlockPos> positionsOrLive(Level level,BlockPos min,BlockPos max,Target target) {
        return adaptivePositions(level,min,max,target,3);
    }
    /** Experimental benchmark control; never used by production AI callers. */
    public static Iterable<BlockPos> positionsOrLiveObjectBaseline(Level level,BlockPos min,BlockPos max,Target target) {
        return adaptivePositions(level,min,max,target,0);
    }
    public static Iterable<BlockPos> positionsOrLivePackedBaseline(Level level,BlockPos min,BlockPos max,Target target) {
        return adaptivePositions(level,min,max,target,1);
    }
    public static Iterable<BlockPos> positionsOrLiveClippedBaseline(Level level,BlockPos min,BlockPos max,Target target) {
        return adaptivePositions(level,min,max,target,2);
    }
    private static Iterable<BlockPos> adaptivePositions(Level level,BlockPos min,BlockPos max,Target target,int mode) {
        for(int x=min.getX()>>4;x<=max.getX()>>4;x++)
            for(int z=min.getZ()>>4;z<=max.getZ()>>4;z++)
                if(!(level.getChunk(x,z,ChunkStatus.FULL,false) instanceof LevelChunk))
                    return BlockPos.betweenClosed(min,max);
        long volume=(max.getX()-(long)min.getX()+1)*(max.getY()-(long)min.getY()+1)*(max.getZ()-(long)min.getZ()+1);
        int budget=(int)Math.max(1,Math.min(256,volume/3));
        var sparse=mode==0?boundedPositions(level,min,max,target,budget):packedBoundedPositions(level,min,max,target,budget,mode>=2,mode==3);
        return sparse==null?BlockPos.betweenClosed(min,max):sparse;
    }
    private TerrainSections() {}
}
