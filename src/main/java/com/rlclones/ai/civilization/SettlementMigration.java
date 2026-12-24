package com.rlclones.ai.civilization;

import com.rlclones.ai.*;
import com.rlclones.clone.Bases;
import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Voluntary migration to an existing verified allied settlement.
 * Server-thread only. No teleport, spawning, or remote withdrawal of resources.
 * Uses EXPLORE so persisted strategy action numbers do not change.
 */
public final class SettlementMigration {
    private record Lease(UUID source,UUID destination,Vec3 target,long until){}
    private static final Map<ServerLevel,Map<UUID,Lease>> LEASES=new WeakHashMap<>();
    private final ClonePlayer self;
    private final Motor motor;
    private final Perception perception;
    private Bases.Base source,destination;
    private Vec3 target;
    private long retryAfter;
    public int completed, reroutes;
    public String lastOutcome="idle";
    private final List<Vec3> failedArrivals=new ArrayList<>();
    public SettlementMigration(ClonePlayer self,Motor motor,Perception perception){
        this.self=self;this.motor=motor;this.perception=perception;
    }
    public boolean active(){return destination!=null;}
    private Bases bases(){return Bases.get(self.getServer());}
    private Map<UUID,Lease> leases(long now){
        var map=LEASES.computeIfAbsent(self.serverLevel(),k->new HashMap<>());
        map.entrySet().removeIf(e->e.getValue().until()<=now);
        return map;
    }
    private boolean safe(long now){
        return !CloneManager.battleRoyaleOn()&&self.isAlive()&&!self.isCreative()&&!self.isSpectator()
                &&self.getFoodData().getFoodLevel()>=14&&self.getHealth()>=self.getMaxHealth()*.75f
                &&FoodAid.foodItems(self)>=FoodAid.RESERVE
                &&Senses.threats(perception,self,now,16).isEmpty();
    }
    private boolean allied(Bases.Base base){
        if(!base.verified()||!base.team.equals(self.cloneTeam())||base.dimension!=self.level().dimension())return false;
        var founder=self.getServer().getPlayerList().getPlayer(base.founderId);
        return founder==null||founder.isAlive()&&!founder.isSpectator()&&Senses.teamOf(founder).equals(base.team);
    }
    private int residents(Bases.Base base){
        int n=0;
        for(var clone:CloneManager.get(self.getServer()).clones())
            if(clone.isAlive()&&bases().homeOf(clone)==base)n++;
        return n;
    }
    private boolean provisions(Bases.Base base){
        for(var pos:base.chests){
            if(!self.serverLevel().hasChunkAt(pos)||!(self.serverLevel().getBlockEntity(pos) instanceof net.minecraft.world.Container chest))continue;
            if(SettlementProvisions.foodIn(chest)>=8)return true;
        }
        return false;
    }
    private Vec3 arrival(Bases.Base base,Map<UUID,Lease> reserved){
        var level=self.serverLevel();
        for(int radius=base.parentSettlementId==null?1:3;radius<=5;radius++)for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            for(int dy=0;dy>=-1;dy--){
                BlockPos p=base.center.offset(dx,dy,dz);
                if(!level.hasChunkAt(p)||p.getY()<=level.getMinBuildHeight()||p.getY()>=level.getMaxBuildHeight()-1)continue;
                if(level.getBlockState(p).isAir()&&level.getBlockState(p.above()).isAir()
                        &&level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP)){
                    Vec3 spot=Vec3.atBottomCenterOf(p);
                    boolean taken=false;
                    for(Vec3 failed:failedArrivals)if(failed.distanceToSqr(spot)<9){taken=true;break;}
                    if(taken)continue;
                    for(var lease:reserved.values())if(lease.destination().equals(base.settlementId)&&lease.target().distanceToSqr(spot)<9){taken=true;break;}
                    if(!taken)return spot;
                }
            }
        }
        return null;
    }
    public boolean begin(long now){
        if(active()||now<retryAfter)return false;
        retryAfter=now+1200;
        failedArrivals.clear();reroutes=0;lastOutcome="checking";
        if(!safe(now))return false;
        var data=bases();
        var map=leases(now);
        var home=data.homeOf(self);
        // A nearby, stocked, verified base is eligible for initial voluntary residence.
        if(home==null){
            Bases.Base best=null;double dist=16*16;
            for(var b:data.bases)if(allied(b)&&provisions(b)){
                double d=self.position().distanceToSqr(Vec3.atCenterOf(b.center));
                if(d<dist){best=b;dist=d;}
            }
            if(best!=null)data.assignHome(self,best);
            return false;
        }
        if(!allied(home)||self.position().distanceToSqr(Vec3.atCenterOf(home.center))>=24*24)return false;
        long leaving=map.values().stream().filter(l->l.source().equals(home.settlementId)).count();
        if(residents(home)-leaving<4)return false; // leave at least three residents
        Bases.Base best=null;Vec3 bestGoal=null;double bestScore=Double.POSITIVE_INFINITY;
        for(var b:data.bases){
            if(b==home||!allied(b)||home.center.distSqr(b.center)<32*32)continue;
            long incoming=map.values().stream().filter(l->l.destination().equals(b.settlementId)).count();
            boolean daughter=home.settlementId.equals(b.parentSettlementId);
            if(residents(b)+incoming>=(daughter?3:2)||!provisions(b))continue;
            double d=self.position().distanceToSqr(Vec3.atCenterOf(b.center));
            if(d>=160*160)continue;
            double score=d-(daughter?160*160:0);
            if(score>=bestScore)continue;
            Vec3 spot=arrival(b,map);if(spot==null)continue;
            best=b;bestGoal=spot;bestScore=score;
        }
        if(best==null)return false;
        source=home;destination=best;target=bestGoal;
        map.put(self.getUUID(),new Lease(home.settlementId,best.settlementId,bestGoal,now+1000));
        motor.resetStuck();lastOutcome="walking";
        return true;
    }
    /** Returns true while walking. Only an actual arrival commits membership. */
    public boolean tick(long now){
        if(!active())return false;
        var lease=leases(now).get(self.getUUID());
        String stop=lease==null?"lease expired":!safe(now)?"unsafe":bases().homeOf(self)!=source?"source membership changed":
                !allied(destination)?"ownership changed":!bases().bases.contains(destination)?"destination removed":
                !provisions(destination)?"food unavailable":null;
        if(stop!=null){lastOutcome=stop;cancel();return false;}
        if(self.position().distanceToSqr(target)<=4){
            int cap=source.settlementId.equals(destination.parentSettlementId)?3:2;
            if(residents(source)>=4&&residents(destination)<cap&&bases().assignHome(self,destination)){
                completed++;lastOutcome="arrived";
            }else lastOutcome="population or membership rejected";
            cancel();return false;
        }
        motor.navigate(target,1.0,false);
        if(motor.stuckCount()>6){
            failedArrivals.add(target);
            if(reroutes>=2){lastOutcome="route blocked";cancel();return false;}
            var map=leases(now);
            Vec3 alternative=arrival(destination,map);
            if(alternative==null){lastOutcome="no alternative arrival";cancel();return false;}
            target=alternative;reroutes++;
            // Keep the original expiry and population reservation; do not renew indefinitely.
            map.put(self.getUUID(),new Lease(lease.source(),lease.destination(),target,lease.until()));
            motor.resetStuck();lastOutcome="rerouting";
        }
        return true;
    }
    public void cancel(){
        var map=LEASES.get(self.serverLevel());
        if(map!=null)map.remove(self.getUUID());
        source=destination=null;target=null;
    }
}
