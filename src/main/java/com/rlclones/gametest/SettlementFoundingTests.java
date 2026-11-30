package com.rlclones.gametest;

import com.rlclones.ai.civilization.SettlementFounding;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("rlclones_founding")
@PrefixGameTestTemplate(false)
public final class SettlementFoundingTests {
    @GameTest(template="arena",batch="founding-site",timeoutTicks=40)
    public static void foundingRequiresLoadedDryFlatUnoccupiedTerrain(GameTestHelper h){
        var level=h.getLevel();
        var start=h.absolutePos(new BlockPos(5,2,5));
        var origin=new BlockPos(start.getX(),level.getMaxBuildHeight()-8,start.getZ());
        for(int x=0;x<5;x++)for(int z=-1;z<5;z++){
            var p=origin.offset(x,0,z);
            level.setBlock(p.below(),Blocks.STONE.defaultBlockState(),3);
            for(int y=0;y<=3;y++)level.setBlock(p.above(y),Blocks.AIR.defaultBlockState(),3);
        }
        try {
            h.assertTrue(SettlementFounding.validSite(level,origin),"flat dry site at open sky");
            level.setBlock(origin,Blocks.STONE.defaultBlockState(),3);
            h.assertTrue(!SettlementFounding.validSite(level,origin),"occupied site rejected");
            level.setBlock(origin,Blocks.AIR.defaultBlockState(),3);
            level.setBlock(origin.below(),Blocks.AIR.defaultBlockState(),3);
            h.assertTrue(!SettlementFounding.validSite(level,origin),"missing floor rejected");
            level.setBlock(origin.below(),Blocks.STONE.defaultBlockState(),3);
            level.setBlock(origin,Blocks.WATER.defaultBlockState(),3);
            h.assertTrue(!SettlementFounding.validSite(level,origin),"water rejected");
        } finally {
            for(int x=0;x<5;x++)for(int z=-1;z<5;z++)for(int y=-1;y<=3;y++)level.setBlock(origin.offset(x,y,z),Blocks.AIR.defaultBlockState(),3);
        }
        h.succeed();
    }
}
