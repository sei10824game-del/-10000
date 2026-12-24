package com.rlclones.gametest;

import com.rlclones.ai.Motor;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.*;

@GameTestHolder("rlclones_recovery")
@PrefixGameTestTemplate(false)
public final class RecoveryTests {
    @AfterBatch(batch="recovery")
    public static void cleanup(ServerLevel level) {GearRecipeTests.cleanup(level);}
    private static void field(Motor motor,String name,Object value) {
        try {var f=Motor.class.getDeclaredField(name);f.setAccessible(true);f.set(motor,value);}
        catch(ReflectiveOperationException e){throw new RuntimeException(e);}
    }
    private static Object call(Motor motor,String name,boolean... arg) {
        try {var method=arg.length==0?Motor.class.getDeclaredMethod(name):Motor.class.getDeclaredMethod(name,boolean.class);
            method.setAccessible(true);return arg.length==0?method.invoke(motor):method.invoke(motor,arg[0]);}
        catch(ReflectiveOperationException e){throw new RuntimeException(e);}
    }
    @GameTest(template="arena",batch="recovery",timeoutTicks=180)
    public static void realMovementRecordsRecoveryAndReportsActualEvidence(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);var motor=c.controller().motor();var goal=h.absoluteVec(new Vec3(14.5,2,7.5));
        for(var p:BlockPos.betweenClosed(h.absolutePos(new BlockPos(2,1,2)),h.absolutePos(new BlockPos(15,1,14))))h.getLevel().setBlock(p,Blocks.STONE.defaultBlockState(),3);
        for(var p:BlockPos.betweenClosed(h.absolutePos(new BlockPos(2,2,2)),h.absolutePos(new BlockPos(15,3,14))))h.getLevel().setBlock(p,Blocks.WATER.defaultBlockState(),3);
        h.onEachTick(()->{motor.navigate(goal,0.5,false);motor.tick();});
        h.runAtTickTime(5,()->{field(motor,"escapeBase",new Vec3(1,0,0));call(motor,"beginRecovery");});
        h.succeedWhen(()->{
            h.assertTrue(c.getCloneBrain().recovery.trials()>0,"actual recovery endpoint adds learning evidence: "+motor.recoveryReport());
            h.assertTrue(c.getCloneBrain().copy().recovery.trials()==c.getCloneBrain().recovery.trials(),"evidence survives brain save/load copy");
            h.assertTrue(c.getCloneBrain().summary().stream().anyMatch(s->s.contains("水中の立て直し")),"brain command exposes real evidence");
        });
    }
    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void lowAirOverridesLearningWithoutRewardingForcedAction(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);var motor=c.controller().motor();c.setAirSupply(0);
        field(motor,"escapeBase",new Vec3(1,0,0));call(motor,"beginRecovery");
        h.assertTrue(!motor.recoveryReport().contains("active=true"),"forced emergency maneuver is not a learning trial");
        h.assertTrue(c.getCloneBrain().recovery.trials()==0,"no reward before outcome");
        try {var f=Motor.class.getDeclaredField("escapeAction");f.setAccessible(true);h.assertTrue(f.getInt(motor)==2,"low air forces upward escape");}
        catch(ReflectiveOperationException e){throw new RuntimeException(e);}
        h.succeed();
    }
    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void strategyDecisionMatchesIndependentQueries(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);
        var observer=c.controller().perception();
        var brain=c.getCloneBrain();
        long now=h.getLevel().getGameTime();
        c.getInventory().clearContent();
        var ore=h.absolutePos(new BlockPos(9,2,7));
        var old=h.getLevel().getBlockState(ore);
        try {
            for(int i=0;i<6;i++) {
                boolean food=(i&1)!=0;
                c.getFoodData().setFoodLevel(i<3?10:20);
                c.getInventory().setItem(0,food?new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,3):net.minecraft.world.item.ItemStack.EMPTY);
                h.getLevel().setBlock(ore,food?Blocks.COAL_ORE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
                if(food)observer.noteBlock(ore);else observer.forgetBlock(ore);
                int expectedState=com.rlclones.ai.Senses.strategyState(observer,c,c,brain,now);
                int expectedMask=com.rlclones.ai.Senses.strategyMask(observer,c,c,now);
                var decision=com.rlclones.ai.Senses.strategyDecision(observer,c,c,brain,now);
                h.assertTrue(expectedState==decision.state(),"paired strategy state matches independent evaluation");
                h.assertTrue(expectedMask==decision.mask(),"paired strategy mask matches independent evaluation");
            }
        } finally {
            observer.forgetBlock(ore);
            h.getLevel().setBlock(ore,old,2);
        }
        h.succeed();
    }
    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void naturalLeafPaletteFilteringMatchesLiveWorld(GameTestHelper h) {
        var level=h.getLevel();
        var min=h.absolutePos(new BlockPos(5,2,5));
        var max=min.offset(4,5,4);
        var pos=min.offset(2,3,2);
        var before=level.getBlockState(pos);
        try {
            for(var state:new net.minecraft.world.level.block.state.BlockState[]{
                Blocks.AIR.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true),
                Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,false),
                Blocks.STONE.defaultBlockState()}) {
                level.setBlock(pos,state,2);
                boolean expected=false;
                for(var q:BlockPos.betweenClosed(min,max)) {
                    var st=level.getBlockState(q);
                    if(st.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock
                        && st.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)
                        && !st.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) {expected=true;break;}
                }
                Boolean actual=com.rlclones.ai.util.TerrainSections.naturalLeavesInLoadedBox(level,min,max);
                h.assertTrue(actual!=null&&actual==expected,"palette filtering must match direct traversal");
            }
        } finally {level.setBlock(pos,before,2);}
        h.succeed();
    }
    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void changingDestinationDoesNotRewardUnrelatedProgress(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);var motor=c.controller().motor();var goal=c.position().add(7,0,0);
        motor.navigate(goal,0.5,false);field(motor,"escapeBase",new Vec3(1,0,0));call(motor,"beginRecovery");
        h.runAtTickTime(10,()->{
            motor.navigate(c.position().add(-7,0,0),0.5,false);call(motor,"finishRecovery",false);
            h.assertTrue(c.getCloneBrain().recovery.trials()==0,"new goal cannot give credit to an earlier trial");h.succeed();
        });
    }

    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void motorLeaseResetPreservesHarvestIntent(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);
        var level=h.getLevel();
        var p=h.absolutePos(new BlockPos(9,2,7));
        h.setBlock(new BlockPos(9,2,7),Blocks.STONE);
        var me=c.getUUID();
        var other=java.util.UUID.randomUUID();
        long now=level.getGameTime();
        try {
            h.assertTrue(com.rlclones.ai.BlockClaims.claim(level,p,me,now),"controller reserves target");
            h.assertTrue(com.rlclones.ai.BlockClaims.active(level,p,c,now),"motor starts mining");
            com.rlclones.ai.BlockClaims.releaseActive(level,p,me);
            h.assertTrue(com.rlclones.ai.BlockClaims.takenByOther(level,p,other,now),"motor reset retains controller intent");
            h.assertFalse(com.rlclones.ai.BlockClaims.claim(level,p,other,now),"second clone cannot acquire reserved target");
            h.assertTrue(com.rlclones.ai.BlockClaims.takenByOther(level,p,other,now+3),"intent outlasts short motor lease");
            com.rlclones.ai.BlockClaims.release(level,p,me);
            h.assertFalse(com.rlclones.ai.BlockClaims.takenByOther(level,p,other,now),"abandoned target released");
            h.assertTrue(com.rlclones.ai.BlockClaims.active(level,p,c,now),"standalone mining lease");
            h.assertFalse(com.rlclones.ai.BlockClaims.takenByOther(level,p,other,now+3),"standalone lease still expires");
        } finally {
            com.rlclones.ai.BlockClaims.release(level,p,me);
        }
        h.succeed();
    }

    @GameTest(template="arena",batch="recovery",timeoutTicks=40)
    public static void resourceExistenceMatchesNearestSelection(GameTestHelper h) {
        var c=GearRecipeTests.clone(h);
        var observer=c.controller().perception();
        var level=h.getLevel();
        var points=new BlockPos[]{h.absolutePos(new BlockPos(5,2,5)),h.absolutePos(new BlockPos(9,2,9)),h.absolutePos(new BlockPos(7,1,7))};
        var previous=new net.minecraft.world.level.block.state.BlockState[points.length];
        for(int i=0;i<points.length;i++)previous[i]=level.getBlockState(points[i]);
        try {
            for(int phase=0;phase<4;phase++){
                for(int i=0;i<points.length;i++){
                    var state=phase==0?Blocks.AIR.defaultBlockState():phase==1?Blocks.OAK_LOG.defaultBlockState():phase==2?Blocks.STONE.defaultBlockState():i%2==0?Blocks.OAK_LOG.defaultBlockState():Blocks.STONE.defaultBlockState();
                    level.setBlock(points[i],state,2);
                    observer.forgetBlock(points[i]);
                    if(!state.isAir())observer.noteBlock(points[i]);
                }
                for(var kind:new com.rlclones.ai.Perception.BlockKind[]{com.rlclones.ai.Perception.BlockKind.LOG,com.rlclones.ai.Perception.BlockKind.STONE})
                    for(double radius:new double[]{0,1,2,4,8,16,24,32,40}){
                        boolean expected=com.rlclones.ai.Senses.nearestBlock(observer,c,kind,radius)!=null;
                        h.assertTrue(expected==com.rlclones.ai.Senses.hasKnownResource(observer,c,kind,radius),"existence must match nearest result: "+kind+" radius "+radius+" phase "+phase);
                    }
            }
        } finally {
            for(int i=0;i<points.length;i++){observer.forgetBlock(points[i]);level.setBlock(points[i],previous[i],2);}
        }
        h.succeed();
    }
}
