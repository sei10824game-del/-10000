package com.rlclones.ai.civilization;

import com.rlclones.ai.*;
import com.rlclones.clone.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** First fission milestone: a real pioneer establishes a small new base.
 * No group teleport, instant buildings, free cargo, or new clone spawning. */
public final class SettlementFounding {
    private record Claim(UUID owner,UUID source,BlockPos center,long until){}
    private static final Map<ServerLevel,Map<UUID,Claim>> CLAIMS=new WeakHashMap<>();
    private final ClonePlayer self;
    private final Motor motor;
    private final Perception perception;
    private final Builder builder;
    private Bases.Base home;
    private BlockPos origin;
    private long retryAfter;
    private int chestTries;
    private boolean hut;
    private BlockPos provisionChest;
    private Bases.Base founded;
    public int stocked;
    public int completed;
    public SettlementFounding(ClonePlayer self,Motor motor,Perception perception){
        this.self=self;this.motor=motor;this.perception=perception;builder=new Builder(self,motor);
    }
    public boolean active(){return origin!=null;}
    private Bases data(){return Bases.get(self.getServer());}
    private Map<UUID,Claim> claims(long now){
        var map=CLAIMS.computeIfAbsent(self.serverLevel(),k->new HashMap<>());
        map.values().removeIf(c->c.until()<=now);
        return map;
    }
    private boolean safe(long now){
        return self.isAlive()&&!self.isCreative()&&!self.isSpectator()&&!CloneManager.battleRoyaleOn()
                &&self.getFoodData().getFoodLevel()>=12&&self.getHealth()>=self.getMaxHealth()*.75
                &&FoodAid.foodItems(self)>=FoodAid.RESERVE
                &&Senses.threats(perception,self,now,16).isEmpty();
    }
    private boolean populated(Bases.Base base){
        int n=0;
        for(var c:CloneManager.get(self.getServer()).clones())if(c.isAlive()&&data().homeOf(c)==base&&++n>=6)return true;
        return false;
    }
    private boolean isolated(BlockPos center,Map<UUID,Claim> claims){
        for(var base:data().bases)if(base.dimension==self.level().dimension()&&base.center.distSqr(center)<32*32)return false;
        for(var claim:claims.values())if(!claim.owner().equals(self.getUUID())&&claim.center().distSqr(center)<32*32)return false;
        return true;
    }
    /** All required blocks must be loaded, flat, dry and replaceable; no chunk loads. */
    public static boolean validSite(ServerLevel level,BlockPos origin){
        if(origin.getY()<=level.getMinBuildHeight()||origin.getY()+3>=level.getMaxBuildHeight())return false;
        for(int dx=0;dx<5;dx++)for(int dz=-1;dz<5;dz++){
            if(dz==-1&&dx!=2)continue;
            BlockPos p=origin.offset(dx,0,dz);
            if(!level.hasChunkAt(p)||!level.getBlockState(p.below()).isCollisionShapeFullBlock(level,p.below())
                    ||!level.getFluidState(p.below()).isEmpty())return false;
            for(int dy=0;dy<=2;dy++){
                BlockPos q=p.above(dy);
                if(!level.getBlockState(q).canBeReplaced()||!level.getFluidState(q).isEmpty())return false;
            }
        }
        return level.canSeeSky(origin.offset(2,3,2));
    }
    private BlockPos site(Map<UUID,Claim> claims){
        var level=self.serverLevel();
        BlockPos feet=self.blockPosition();
        for(int radius:new int[]{32,48,64})for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            if(dx==0&&dz==0)continue;
            BlockPos col=feet.offset(dx*radius,0,dz*radius);
            if(!level.hasChunkAt(col))continue;
            int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,col.getX(),col.getZ());
            if(Math.abs(y-feet.getY())>4)continue;
            BlockPos center=new BlockPos(col.getX(),y,col.getZ());
            BlockPos candidate=center.offset(-2,0,-2);
            if(isolated(center,claims)&&validSite(level,candidate))return candidate;
        }
        return null;
    }
    public boolean begin(long now){
        if(active()||now<retryAfter)return false;
        retryAfter=now+2400;
        if(!safe(now)||FoodAid.foodItems(self)<16||self.getInventory().countItem(Items.CHEST)<1||Builder.buildingBlocks(self)<Builder.BLOCKS)return false;
        var base=data().homeOf(self);
        if(base==null||self.position().distanceToSqr(Vec3.atCenterOf(base.center))>=24*24||!populated(base))return false;
        var claims=claims(now);
        for(var claim:claims.values())if(claim.source().equals(base.settlementId))return false;
        BlockPos chosen=site(claims);
        if(chosen==null)return false;
        home=base;origin=chosen;hut=false;chestTries=0;provisionChest=null;founded=null;
        claims.put(self.getUUID(),new Claim(self.getUUID(),base.settlementId,Builder.centerOf(chosen),now+4200));
        builder.start(origin);motor.resetStuck();return true;
    }
    public boolean tick(long now){
        if(!active())return false;
        if(provisionChest!=null)return provision(now);
        var claims=claims(now);
        if(!safe(now)||!claims.containsKey(self.getUUID())||data().homeOf(self)!=home
                ||!isolated(Builder.centerOf(origin),claims)){cancel();return false;}
        var level=self.serverLevel();
        if(!level.hasChunkAt(Builder.centerOf(origin))){cancel();return false;}
        if(!hut){
            var result=builder.tick();
            if(result==Builder.Status.WORKING)return true;
            if(result!=Builder.Status.DONE||builder.placed<Builder.BLOCKS){cancel();return false;}
            hut=true;
        }
        // Builder may skip blocked cells; require all walls and roof to exist before registration.
        for(int x=0;x<5;x++)for(int z=0;z<5;z++)for(int y=0;y<3;y++){
            boolean required=y==2||((x==0||x==4||z==0||z==4)&&!(x==2&&z==0));
            if(required&&!level.getBlockState(origin.offset(x,y,z)).isCollisionShapeFullBlock(level,origin.offset(x,y,z))){
                cancel();return false;
            }
        }
        int slot=-1;
        for(int i=0;i<self.getInventory().items.size();i++)if(self.getInventory().items.get(i).is(Items.CHEST)){slot=i;break;}
        if(slot<0){cancel();return false;}
        for(BlockPos p:Builder.chestSpots(origin)){
            if(!level.getBlockState(p).canBeReplaced())continue;
            Equipment.select(self,slot);
            if(!motor.placeBlockAt(p))continue;
            if(!(level.getBlockEntity(p) instanceof ChestBlockEntity chest)){cancel();return false;}
            var data=data();
            var base=data.addOwned(level.dimension(),Builder.centerOf(origin),self,home);
            data.addChest(base,p);data.record(level.dimension(),p,chest);
            if(!data.assignHome(self,base)){cancel();return false;}
            completed++;
            founded=base;provisionChest=p;chestTries=0;
            return true;
        }
        if(++chestTries>=40){cancel();return false;}
        return true;
    }
    /** A completed hut remains real even when stocking is interrupted. */
    private boolean provision(long now){
        var level=self.serverLevel();
        if(!safe(now)||data().homeOf(self)!=founded||!level.hasChunkAt(provisionChest)
                ||!(level.getBlockEntity(provisionChest) instanceof ChestBlockEntity chest)
                ||self.getEyePosition().distanceToSqr(Vec3.atCenterOf(provisionChest))>Motor.BLOCK_REACH*Motor.BLOCK_REACH
                ||++chestTries>40){cancel();return false;}
        motor.stop();
        if(self.containerMenu instanceof net.minecraft.world.inventory.ChestMenu menu&&menu.getContainer()==chest){
            stocked+=SettlementProvisions.deposit(self,chest,8);
            data().record(level.dimension(),provisionChest,chest);
            cancel();return false;
        }
        if(self.containerMenu!=self.inventoryMenu){cancel();return false;}
        Vec3 center=Vec3.atCenterOf(provisionChest);
        motor.lookAt(center);
        var face=net.minecraft.core.Direction.getNearest(self.getX()-center.x,self.getEyeY()-center.y,self.getZ()-center.z);
        Vec3 hit=center.add(face.getStepX()*.5,face.getStepY()*.5,face.getStepZ()*.5);
        self.gameMode.useItemOn(self,level,self.getMainHandItem(),net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(hit,face,provisionChest,false));
        self.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }
    public void cancel(){
        var map=CLAIMS.get(self.serverLevel());
        if(map!=null)map.remove(self.getUUID());
        if(provisionChest!=null&&self.containerMenu instanceof net.minecraft.world.inventory.ChestMenu menu
                &&menu.getContainer()==self.serverLevel().getBlockEntity(provisionChest))self.closeContainer();
        home=null;origin=null;hut=false;provisionChest=null;founded=null;
    }
}
