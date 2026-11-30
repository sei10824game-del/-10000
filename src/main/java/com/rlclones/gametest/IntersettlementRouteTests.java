package com.rlclones.gametest;

import com.rlclones.ai.Motor;
import com.rlclones.ai.civilization.CivicWork;
import com.rlclones.clone.Bases;
import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder("rlclones_intersettlement")
@PrefixGameTestTemplate(false)
public final class IntersettlementRouteTests {
    private static final List<Bases.Base> CREATED = new ArrayList<>();

    @AfterBatch(batch="intersettlement-real")
    public static void cleanup(ServerLevel level) {
        var manager=CloneManager.get(level.getServer());
        for(var clone:new ArrayList<>(manager.clones()))
            if(clone.cloneTeam().equals("real-haul-test")){
                clone.controller().civicWork().cancel();
                manager.workBoard().cancel(CivicWork.key(clone,"minecraft:iron_ingot"));
            }
        GearRecipeTests.cleanup(level);
        var bases=Bases.get(level.getServer());
        bases.bases.removeAll(CREATED);
        bases.setDirty();
        CREATED.clear();
        Motor.clearSharedPaths();
    }

    private static ClonePlayer actor(GameTestHelper h,int x) {
        var c=GearRecipeTests.clone(h);
        Vec3 pos=h.absoluteVec(new Vec3(x+.5,2,7.5));
        c.teleportTo(pos.x,pos.y,pos.z);
        c.setCloneTeam("real-haul-test");
        c.getFoodData().setFoodLevel(20);
        c.setHealth(c.getMaxHealth());
        c.setOnGround(true);
        return c;
    }

    @GameTest(template="arena",batch="intersettlement-real",timeoutTicks=1800)
    public static void courierWalksBetweenActualBasesAndRecipientCollectsCargo(GameTestHelper h) {
        // This extended fixture runs in an isolated namespace in a disposable world.
        // An unobstructed three-block-wide corridor makes a repeatable >64 block journey.
        for(int x=3;x<=87;x++)for(int z=5;z<=9;z++)for(int y=1;y<=5;y++){
            boolean wall=z==5||z==9||x==3||x==87||y==1||y==5;
            h.setBlock(new BlockPos(x,y,z),wall?Blocks.STONE:Blocks.AIR);
        }
        var courier=actor(h,5);
        var recipient=actor(h,81);
        var start=courier.position();
        courier.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,16));
        var bases=Bases.get(h.getLevel().getServer());
        CREATED.add(bases.add(h.getLevel().dimension(),courier.blockPosition(),courier.getGameProfile().getName()));
        CREATED.add(bases.add(h.getLevel().dimension(),recipient.blockPosition(),recipient.getGameProfile().getName()));
        var work=courier.controller().civicWork();
        h.assertTrue(courier.distanceTo(recipient)>64,"a real long-distance route, not local handoff");
        h.assertTrue(CivicWork.post(recipient,"minecraft:iron_ingot",4),"real request");
        h.assertTrue(work.begin()&&work.intersettlementTrips==1,"long-haul accepted");
        h.assertTrue(recipient.getInventory().countItem(Items.IRON_INGOT)==0,"nothing delivered remotely");
        h.onEachTick(()->{
            if(work.completed==0)work.tick();
            courier.controller().motor().tick();
        });
        h.succeedWhen(()->{
            h.assertTrue(work.completed==1,"physical long haul completes");
            h.assertTrue(courier.position().distanceTo(start)>64,"courier actually traversed the corridor");
            h.assertTrue(recipient.getInventory().countItem(Items.IRON_INGOT)==4,"recipient collected exactly four real ingots");
            h.assertTrue(courier.getInventory().countItem(Items.IRON_INGOT)==12,"courier retained twelve; no duplication or deletion");
            var board=CloneManager.get(h.getLevel().getServer()).workBoard();
            h.assertTrue(board.find(CivicWork.key(recipient,"minecraft:iron_ingot"),h.getLevel().getGameTime())==null,"completed request removed");
        });
    }
}
