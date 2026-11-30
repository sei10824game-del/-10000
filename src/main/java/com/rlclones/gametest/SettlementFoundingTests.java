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
    @AfterBatch(batch="founding-stock") public static void cleanupStock(net.minecraft.server.level.ServerLevel level){GearRecipeTests.cleanup(level);}
    @GameTest(template="arena",batch="founding-stock",timeoutTicks=40)
    public static void pioneerStocksOnlyRealSurplusThroughCorrectChestMenu(GameTestHelper h){
        var c=GearRecipeTests.clone(h);
        var p=new BlockPos(8,2,7);
        h.setBlock(p,Blocks.CHEST);h.setBlock(p.above(),Blocks.AIR);
        var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)h.getLevel().getBlockEntity(h.absolutePos(p));
        c.getInventory().setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,16));
        h.assertTrue(com.rlclones.ai.civilization.SettlementProvisions.deposit(c,chest,8)==0,"no remote or closed-menu deposit");
        c.openMenu(chest);
        try {
            h.assertTrue(com.rlclones.ai.civilization.SettlementProvisions.deposit(c,chest,8)==8,"actual eight food stocked");
            h.assertTrue(chest.countItem(net.minecraft.world.item.Items.BREAD)==8&&c.getInventory().countItem(net.minecraft.world.item.Items.BREAD)==8,"exact conservation");
            h.assertTrue(com.rlclones.ai.civilization.SettlementProvisions.deposit(c,chest,8)==0,"already stocked, no excess transfer");
            chest.clearContent();
            for(int i=0;i<chest.getContainerSize();i++)chest.setItem(i,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE,64));
            h.assertTrue(com.rlclones.ai.civilization.SettlementProvisions.deposit(c,chest,8)==0&&c.getInventory().countItem(net.minecraft.world.item.Items.BREAD)==8,"full chest loses nothing");
            chest.clearContent();
            h.assertTrue(com.rlclones.ai.civilization.SettlementProvisions.deposit(c,chest,8)==4&&c.getInventory().countItem(net.minecraft.world.item.Items.BREAD)==4,"personal food reserve protected");
        } finally {c.closeContainer();}
        h.succeed();
    }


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
