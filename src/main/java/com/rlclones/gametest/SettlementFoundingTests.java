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


    private static final java.util.List<com.rlclones.clone.Bases.Base> PIONEER_BASES=new java.util.ArrayList<>();
    private static final java.util.Map<BlockPos,net.minecraft.world.level.block.state.BlockState> PIONEER_TERRAIN=new java.util.LinkedHashMap<>();
    @AfterBatch(batch="founding-real") public static void cleanupPioneer(net.minecraft.server.level.ServerLevel level){
        var manager=com.rlclones.clone.CloneManager.get(level.getServer());
        for(var c:new java.util.ArrayList<>(manager.clones()))if(c.cloneTeam().equals("pioneer-e2e"))c.controller().founding().cancel();
        GearRecipeTests.cleanup(level);
        var data=com.rlclones.clone.Bases.get(level.getServer());
        data.bases.removeIf(b->PIONEER_BASES.contains(b)||b.team.equals("pioneer-e2e"));data.setDirty();PIONEER_BASES.clear();
        PIONEER_TERRAIN.forEach((p,state)->{
            if(level.getBlockEntity(p) instanceof net.minecraft.world.Container chest)chest.clearContent(); // (or the bread falls out, for the next pioneer to pick up)
            level.setBlock(p,state,3);
        });PIONEER_TERRAIN.clear();
        com.rlclones.ai.Motor.clearSharedPaths();
    }
    @GameTest(template="arena",batch="founding-real",timeoutTicks=4200)
    public static void pioneerWalksBuildsAndStocksAnEntireNewSettlement(GameTestHelper h){
        var level=h.getLevel();var seed=h.absolutePos(new BlockPos(7,2,7));
        var center=new BlockPos(seed.getX(),level.getMaxBuildHeight()-10,seed.getZ());
        // Flat sky-open test terrain; nothing pre-built at the destination.
        for(int x=-4;x<=38;x++)for(int z=-5;z<=5;z++)for(int dy=-1;dy<=3;dy++){
            BlockPos p=center.offset(x,dy,z);
            PIONEER_TERRAIN.put(p,level.getBlockState(p));
            level.setBlock(p,dy==-1?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
        }
        var data=com.rlclones.clone.Bases.get(level.getServer());
        var pioneer=GearRecipeTests.clone(h);
        pioneer.teleportTo(center.getX()+.5,center.getY(),center.getZ()+.5);
        pioneer.setCloneTeam("pioneer-e2e");pioneer.getFoodData().setFoodLevel(20);pioneer.setHealth(pioneer.getMaxHealth());pioneer.setOnGround(true);
        var old=data.addOwned(level.dimension(),center,pioneer);PIONEER_BASES.add(old);
        var residents=new java.util.ArrayList<com.rlclones.clone.ClonePlayer>();
        for(int i=0;i<5;i++){
            var c=GearRecipeTests.clone(h);c.setCloneTeam("pioneer-e2e");
            c.teleportTo(center.getX()-1.5,center.getY(),center.getZ()-3.5+i);
            c.setOnGround(true);residents.add(c);h.assertTrue(data.assignHome(c,old),"original resident");
        }
        var inv=pioneer.getInventory();var items=net.minecraft.world.item.Items.COBBLESTONE;
        inv.setItem(0,new net.minecraft.world.item.ItemStack(items,64));
        inv.setItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,16));
        inv.setItem(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHEST));
        var work=pioneer.controller().founding();
        var start=pioneer.position();long now=level.getGameTime();
        h.assertTrue(work.begin(now),"crowded source and real materials permit founding");
        h.assertTrue(data.homeOf(pioneer)==old,"no membership transfer before building");
        h.onEachTick(()->{
            if(work.active())work.tick(level.getGameTime());
            pioneer.controller().motor().tick();
        });
        h.succeedWhen(()->{
            h.assertTrue(work.completed==1,"pioneer completed a real hut");
            h.assertTrue(work.stocked==8&&!work.active(),"new chest stocked through normal interaction");
            var dest=data.homeOf(pioneer);
            h.assertTrue(dest!=null&&dest!=old&&dest.verified()&&dest.center.distSqr(old.center)>=32*32,"distinct verified settlement");
            h.assertTrue(pioneer.position().distanceTo(start)>28,"pioneer really traveled");
            h.assertTrue(dest.chests.size()==1&&inv.countItem(net.minecraft.world.item.Items.CHEST)==0,"one physical chest placed");
            h.assertTrue(inv.countItem(items)==9,"exactly 55 real building blocks consumed");
            var origin=dest.center.offset(-2,0,-2);
            for(int x=0;x<5;x++)for(int z=0;z<5;z++)for(int y=0;y<3;y++){
                boolean required=y==2||((x==0||x==4||z==0||z==4)&&!(x==2&&z==0));
                if(required)h.assertTrue(level.getBlockState(origin.offset(x,y,z)).is(Blocks.COBBLESTONE),"wall/roof cell actually constructed");
            }
            var chest=(net.minecraft.world.Container)level.getBlockEntity(dest.chests.get(0));
            h.assertTrue(chest.countItem(net.minecraft.world.item.Items.BREAD)==8&&inv.countItem(net.minecraft.world.item.Items.BREAD)==8,"food conserved: chest "+chest.countItem(net.minecraft.world.item.Items.BREAD)+", pack "+inv.countItem(net.minecraft.world.item.Items.BREAD)+", food level "+pioneer.getFoodData().getFoodLevel());
            for(var resident:residents)h.assertTrue(data.homeOf(resident)==old,"five original residents remain");
        });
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
