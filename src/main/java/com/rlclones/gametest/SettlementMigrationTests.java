package com.rlclones.gametest;

import com.rlclones.clone.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

@GameTestHolder("rlclones_migration")
@PrefixGameTestTemplate(false)
public final class SettlementMigrationTests {
    private static final List<Bases.Base> CREATED=new ArrayList<>();
    @AfterBatch(batch="settlement-move") public static void cleanup(ServerLevel level){
        for(var c:new ArrayList<>(CloneManager.get(level.getServer()).clones()))
            if(c.cloneTeam().equals("migration-test"))c.controller().migration().cancel();
        GearRecipeTests.cleanup(level);
        var data=Bases.get(level.getServer());data.bases.removeAll(CREATED);data.setDirty();CREATED.clear();
    }
    private static ClonePlayer actor(GameTestHelper h,int x){
        var c=GearRecipeTests.clone(h);
        Vec3 pos=h.absoluteVec(new Vec3(x+.5,2,7.5));
        c.teleportTo(pos.x,pos.y,pos.z);c.setCloneTeam("migration-test");
        c.getFoodData().setFoodLevel(20);c.setHealth(c.getMaxHealth());
        c.getInventory().setItem(0,new ItemStack(Items.BREAD,16));c.setOnGround(true);
        return c;
    }
    @GameTest(template="arena",batch="settlement-move",timeoutTicks=1000)
    public static void crowdedHomeSendsOneResidentToStockedAlliedSettlement(GameTestHelper h){
        for(int x=3;x<=65;x++)for(int z=4;z<=10;z++)for(int y=1;y<=5;y++){
            boolean wall=z==4||z==10||x==3||x==65||y==1||y==5;
            h.setBlock(new BlockPos(x,y,z),wall?Blocks.STONE:Blocks.AIR);
        }
        var mover=actor(h,5);var a=actor(h,6);var b=actor(h,7);var c=actor(h,8);var host=actor(h,55);
        var data=Bases.get(h.getLevel().getServer());var dim=h.getLevel().dimension();
        var home=data.addOwned(dim,mover.blockPosition(),mover);
        var dest=data.addOwned(dim,host.blockPosition(),host);
        CREATED.add(home);CREATED.add(dest);
        for(var resident:List.of(a,b,c))h.assertTrue(data.assignHome(resident,home),"original residents assigned");
        BlockPos local=new BlockPos(55,2,5),world=h.absolutePos(local);
        h.setBlock(local,Blocks.CHEST);
        var chest=(Container)h.getLevel().getBlockEntity(world);
        chest.setItem(0,new ItemStack(Items.BREAD,32));data.addChest(dest,world);data.record(dim,world,chest);
        var migration=mover.controller().migration();
        long now=h.getLevel().getGameTime();
        h.assertTrue(migration.begin(now),"crowded source and stocked destination produce migration");
        h.assertTrue(data.homeOf(mover)==home,"membership unchanged before arrival");
        h.assertTrue(!a.controller().migration().begin(now),"one outgoing lease preserves source population");
        Vec3 start=mover.position();
        h.onEachTick(()->{if(migration.active())migration.tick(h.getLevel().getGameTime());mover.controller().motor().tick();});
        h.succeedWhen(()->{
            h.assertTrue(migration.completed==1,"real movement completes migration: "+migration.lastOutcome+" at "+h.relativeVec(mover.position()));
            h.assertTrue(mover.position().distanceTo(start)>30,"mover physically traveled");
            h.assertTrue(data.homeOf(mover)==dest,"membership changed on arrival");
            for(var resident:List.of(a,b,c))h.assertTrue(data.homeOf(resident)==home,"three residents remain");
            h.assertTrue(chest.countItem(Items.BREAD)==32,"no remote food withdrawal");
        });
    }
    @AfterBatch(batch="settlement-daughter") public static void cleanupDaughter(ServerLevel level){cleanup(level);com.rlclones.ai.Motor.clearSharedPaths();}
    @GameTest(template="arena",batch="settlement-daughter",timeoutTicks=1000)
    public static void daughterSettlementReservesTwoArrivalsAndPreservesThreeResidents(GameTestHelper h){
        for(int x=3;x<=65;x++)for(int z=2;z<=13;z++)for(int y=1;y<=5;y++){
            boolean wall=z==2||z==13||x==3||x==65||y==1||y==5;
            h.setBlock(new BlockPos(x,y,z),wall?Blocks.STONE:Blocks.AIR);
        }
        var a=actor(h,5);var b=actor(h,6);var c=actor(h,7);var d=actor(h,8);var e=actor(h,9);var host=actor(h,10);
        // Separate the two starting lanes; stationary residents still remain nearby.
        var bStart=h.absoluteVec(new Vec3(6.5,2,10.5));b.teleportTo(bStart.x,bStart.y,bStart.z);
        for(var resident:List.of(c,d,e)){
            var p=resident.position();var side=h.absoluteVec(new Vec3(7.5,2,4.5));
            resident.teleportTo(p.x,p.y,side.z);
        }
        var data=Bases.get(h.getLevel().getServer());var dim=h.getLevel().dimension();
        var home=data.addOwned(dim,a.blockPosition(),a);
        CREATED.add(home);
        for(var resident:List.of(b,c,d,e,host))h.assertTrue(data.assignHome(resident,home),"source membership");
        var destPos=h.absoluteVec(new Vec3(55.5,2,7.5));host.teleportTo(destPos.x,destPos.y,destPos.z);
        var dest=data.addOwned(dim,host.blockPosition(),host,home);CREATED.add(dest);
        h.assertTrue(data.assignHome(host,dest),"pioneer registered daughter settlement");
        BlockPos local=new BlockPos(55,2,5),world=h.absolutePos(local);
        h.setBlock(local,Blocks.CHEST);
        var chest=(Container)h.getLevel().getBlockEntity(world);
        chest.setItem(0,new ItemStack(Items.BREAD,32));data.addChest(dest,world);data.record(dim,world,chest);
        var ma=a.controller().migration();var mb=b.controller().migration();
        long now=h.getLevel().getGameTime();
        h.assertTrue(ma.begin(now)&&mb.begin(now),"daughter reserves two real migrants");
        h.assertTrue(!c.controller().migration().begin(now),"third migrant denied to preserve source population");
        h.assertTrue(data.homeOf(a)==home&&data.homeOf(b)==home,"reservation is not arrival");
        h.onEachTick(()->{
            if(ma.active())ma.tick(h.getLevel().getGameTime());
            a.controller().motor().tick();
            if(mb.active())mb.tick(h.getLevel().getGameTime());
            b.controller().motor().tick();
        });
        h.succeedWhen(()->{
            h.assertTrue(ma.completed==1&&mb.completed==1,"both residents physically arrived: A="+ma.lastOutcome+" completed="+ma.completed+" pos="+a.position()+" stuck="+a.controller().motor().stuckCount()+" B="+mb.lastOutcome+" completed="+mb.completed+" pos="+b.position()+" stuck="+b.controller().motor().stuckCount());
            h.assertTrue(data.homeOf(a)==dest&&data.homeOf(b)==dest&&data.homeOf(host)==dest,"three daughter residents");
            for(var resident:List.of(c,d,e))h.assertTrue(data.homeOf(resident)==home,"three source residents remain");
            h.assertTrue(chest.countItem(Items.BREAD)==32,"migration creates or removes no supplies");
            var restored=Bases.load(data.save(new net.minecraft.nbt.CompoundTag()));
            h.assertTrue(restored.homeOf(host)!=null&&home.settlementId.equals(restored.homeOf(host).parentSettlementId),"lineage survives save");
        });
    }

}
