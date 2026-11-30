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
            h.assertTrue(migration.completed==1,"real movement completes migration");
            h.assertTrue(mover.position().distanceTo(start)>30,"mover physically traveled");
            h.assertTrue(data.homeOf(mover)==dest,"membership changed on arrival");
            for(var resident:List.of(a,b,c))h.assertTrue(data.homeOf(resident)==home,"three residents remain");
            h.assertTrue(chest.countItem(Items.BREAD)==32,"no remote food withdrawal");
        });
    }
}
