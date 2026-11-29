package com.rlclones.ai.util;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.Random;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class WaterMapTest {
    @Test void matchesOriginalAcrossNegativeCoordinatesAndBoundaries(){
        Random random=new Random(10824);
        for(int round=0;round<200;round++){
            BlockPos feet=new BlockPos(-35+round,-32,17-round);
            var sources=new HashSet<BlockPos>();
            for(int i=0;i<round%40;i++)sources.add(feet.offset(random.nextInt(25)-12,random.nextInt(8)-3,random.nextInt(25)-12));
            var map=new WaterMap(feet,sources::contains);
            for(int i=0;i<200;i++){
                var p=feet.offset(random.nextInt(19)-9,random.nextInt(8)-4,random.nextInt(19)-9);
                assertEquals(WaterMap.live(p,sources::contains),map.near(p));
            }
        }
    }
    @Test void overlappingDrySearchReadsEachCellOnlyOnce(){
        var reads=new AtomicInteger();
        var map=new WaterMap(BlockPos.ZERO,p->{reads.incrementAndGet();return false;});
        for(int z=-6;z<=6;z++)for(int y=-2;y<=1;y++)for(int x=-6;x<=6;x++)
            assertFalse(map.near(new BlockPos(x,y,z)));
        assertEquals(21*21*5,reads.get());
        assertFalse(map.near(BlockPos.ZERO));
        assertEquals(21*21*5,reads.get());
    }
    @Test void newScopeReflectsWaterChanges(){
        var sources=new HashSet<BlockPos>();
        assertFalse(new WaterMap(BlockPos.ZERO,sources::contains).near(BlockPos.ZERO));
        sources.add(new BlockPos(4,1,-4));
        assertTrue(new WaterMap(BlockPos.ZERO,sources::contains).near(BlockPos.ZERO));
        sources.clear();
        assertFalse(new WaterMap(BlockPos.ZERO,sources::contains).near(BlockPos.ZERO));
    }
}
