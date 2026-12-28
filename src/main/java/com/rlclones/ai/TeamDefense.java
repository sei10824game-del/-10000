package com.rlclones.ai;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Local witnessed combat interrupts work; dangerous enemies are met together rather than one at a time. */
public final class TeamDefense {
    private static final Map<UUID,Long> CALLS=new LinkedHashMap<>();
    private record Notice(UUID victim,UUID attacker){}
    private static final Map<Notice,Long> NOTICES=new LinkedHashMap<>();
    private final ClonePlayer self;private final Perception perception;private final Motor motor;
    private ClonePlayer rescueVictim;
    private Vec3 rescuePosition;
    private final RescueRoute rescueRoute;
    private Entity alerted,stageEnemy,intent;private long alertUntil,stageCheck,intentAt=Long.MIN_VALUE;private int ready,required;private Vec3 rallyGoal;
    public int alerts,joins,regroups;public String debug="";
    public TeamDefense(ClonePlayer self,Perception perception,Motor motor){this.self=self;this.perception=perception;this.motor=motor;this.rescueRoute=new RescueRoute(self,motor);}
    public static void clear(){CALLS.clear();NOTICES.clear();BATTLES.clear();}
    public boolean rescuePending(long now){return rescueVictim!=null&&rescueVictim!=self&&rescueVictim.isAlive()&&!rescueVictim.isRemoved()&&rescueVictim.level()==self.level()&&rescuePosition!=null&&now<alertUntil&&alerted!=null&&alerted.isAlive()&&alerted.level()==self.level()&&self.position().distanceToSqr(rescuePosition)<32*32&&(rescuePosition.y-self.getY()>2.5||rescueRoute.active());}
    public boolean rescueFor(Entity e,long now){return e==alerted&&rescuePending(now);}
    public boolean rescueTick(long now){if(!rescuePending(now)){rescueRoute.reset();return false;}return rescueRoute.tick(rescuePosition,now);}
    public boolean navigateHelp(Vec3 position,long now){return rescueRoute.tick(position,now);}
    public boolean marked(Entity e,long now){return e!=null&&e==alerted&&now<alertUntil&&e.isAlive()&&e.level()==self.level()&&(rescueFor(e,now)||!self.controller().unreachable(e,now));}
    public Entity visible(long now){
        if(intentAt==now)return intent!=null&&self.controller().unreachable(intent,now)?null:intent;intentAt=now;
        Entity best=null;double distance=24*24;
        for(var seen:com.rlclones.clone.ClonePlayer.playersFight()?perception.visible():perception.visibleOthers())if(now-seen.lastSeen<=10&&Senses.isHostileTo(seen.entity,self)&&seen.alive()){
            double d=seen.entity.distanceToSqr(self);if(d<distance){distance=d;best=seen.entity;}}
        if(marked(alerted,now)&&alerted.distanceToSqr(self)<24*24&&perception.canSee(alerted))best=alerted;
        return intent=best;
    }
    public boolean engage(long now){return rescuePending(now)||visible(now)!=null||marked(alerted,now)&&alerted.distanceToSqr(self)<24*24||battle(now)!=null;}

    /** Who has been hurting ours lately, and when it last did: a fight that shows from afar. */
    private static final Map<Entity,Long> BATTLES=new LinkedHashMap<>();
    private Entity battle;
    private long battleUntil,battleCheck;
    public int battles;

    /**
     * A fight beyond the 24 blocks of the ordinary alarm, seen with our own eyes: gone to when the enemy is more than one of us can handle, as far as
     * we see; when it is not, from 48 blocks by those with nothing better to do. (In a big arena most stood at the walls while the others fought.)
     */
    public Entity battle(long now){
        if(battle!=null&&(now>=battleUntil||!battle.isAlive()||battle.level()!=self.level()))battle=null;
        if(now<battleCheck&&battleCheck-now<=60)return battle;
        battleCheck=now+40+self.getId()%20;
        var option=self.controller().option();
        if(BATTLES.isEmpty()||option==com.rlclones.ai.strategy.Option.QUEST||option==com.rlclones.ai.strategy.Option.FLEE||com.rlclones.clone.CloneManager.coward()
                ||com.rlclones.clone.CloneManager.fleeAllowed()&&self.getHealth()<self.getMaxHealth()*.5f)return battle=null;
        BATTLES.entrySet().removeIf(b->now-b.getValue()>200||now<b.getValue()||!b.getKey().isAlive());
        boolean idle=option==null||option==com.rlclones.ai.strategy.Option.FIGHT||option==com.rlclones.ai.strategy.Option.EXPLORE||option==com.rlclones.ai.strategy.Option.REST
                ||option==com.rlclones.ai.strategy.Option.FOLLOW||option==com.rlclones.ai.strategy.Option.JOIN;
        Entity best=null;double nearest=Double.MAX_VALUE,range=perception.maxRange();
        for(Entity e:BATTLES.keySet()){
            if(e.level()!=self.level()||!Senses.isHostileTo(e,self)||self.controller().unreachable(e,now))continue;
            double d=e.distanceToSqr(self),far=required(e)>=2?range:idle?Math.min(48,range):0;
            if(d<nearest&&d<far*far){nearest=d;best=e;}
        }
        if(best==null||nearest>24*24&&!line(self.getEyePosition(),best.getEyePosition()))return battle=null;
        if(best!=battle)battles++;
        battleUntil=now+200;
        return battle=best;
    }

    /** On the way to it. False once it is close enough for the ordinary fight. */
    public boolean goToBattle(long now){
        if(battle(now)==null)return false;
        if(battle.distanceToSqr(self)<20*20){
            alerted=battle;alertUntil=now+100;intentAt=Long.MIN_VALUE;rescueVictim=null;
            perception.hear(battle,battle.position(),now);
            return false;
        }
        debug="to a fight "+(int)battle.distanceTo(self)+" blocks off";
        motor.navigate(battle.position(),2,true);
        return true;
    }

    public static void attacked(ClonePlayer victim,Entity attacker,long now){attacked(victim,attacker,now,0);}
    public static void attacked(ClonePlayer victim,Entity attacker,long now,float amount){
        if(attacker==null||attacker==victim||!attacker.isAlive()||Senses.isAllyOf(attacker,victim)||com.rlclones.clone.CloneMobs.playerSide(attacker))return;
        Spawners.hurt(victim,attacker,now,amount);
        if(CALLS.containsKey(attacker.getUUID())&&now-CALLS.get(attacker.getUUID())<10)return;
        if(CALLS.size()>=256)CALLS.remove(CALLS.keySet().iterator().next());CALLS.put(attacker.getUUID(),now);
        if(BATTLES.size()<64||BATTLES.containsKey(attacker))BATTLES.put(attacker,now);
        boolean published=false;
        for(Player p:victim.level().players())if(p instanceof ClonePlayer c&&c.isAiEnabled()&&Senses.isAllyOf(c,victim)&&c.distanceToSqr(victim)<24*24){
            if(c!=victim&&c.distanceToSqr(victim)>8*8&&!c.controller().perception().canSee(attacker)&&!(c.distanceToSqr(victim)<16*16&&c.controller().perception().canSee(victim))&&!(victim.getY()-c.getY()>2.5&&c.distanceToSqr(victim)<16*16))continue;
            if(c!=victim&&!published){
                published=true;
                Notice key=new Notice(victim.getUUID(),attacker.getUUID());Long previous=NOTICES.get(key);
                if(previous==null||now<previous||now-previous>=100){
                    var pos=victim.blockPosition();
                    Chat.publish(victim,net.minecraft.network.chat.Component.literal("敵と交戦中！ "+pos.toShortString()+" に応援を頼む。敵: ").append(attacker.getType().getDescription()),"DEFENSE "+pos.getX()+" "+pos.getY()+" "+pos.getZ()+" "+Perception.typeId(attacker));
                    if(NOTICES.size()>=256&&!NOTICES.containsKey(key))NOTICES.remove(NOTICES.keySet().iterator().next());
                    NOTICES.put(key,now);
                }
            }
            if(c!=victim&&amount>0)c.getCloneBrain().knowledge(Perception.typeId(attacker)).receivedDamage.add(amount);
            var defense=c.controller().defense();defense.intentAt=Long.MIN_VALUE;defense.alerted=attacker;defense.alertUntil=now+(victim.getY()-c.getY()>2.5?400:100);defense.rescueVictim=victim;defense.rescuePosition=victim.position();defense.alerts++;
            c.controller().perception().hear(attacker,attacker.position(),now);
        }
    }
    private boolean line(Vec3 from,Vec3 to){return com.rlclones.ai.util.Sight.clip(self.level(),from,to,net.minecraft.world.level.ClipContext.Block.COLLIDER,self).getType()==net.minecraft.world.phys.HitResult.Type.MISS;}
    private boolean supporting(ClonePlayer c,Entity enemy){return c==self||c.distanceToSqr(self)<=36&&line(self.getEyePosition(),c.getEyePosition())||Equipment.rangedSlot(c)>=0&&line(c.getEyePosition(),enemy.getEyePosition());}
    public int required(Entity enemy){
        var k=self.getCloneBrain().knowledgeIfPresent(Perception.typeId(enemy));
        if(enemy instanceof LivingEntity e&&e.getMaxHealth()>self.getMaxHealth()*3)return 3;
        if(k!=null&&(k.agentsKilled>=3||k.receivedDamage.known()&&k.receivedDamage.get()>=self.getMaxHealth()*.4))return 3;
        if(k!=null&&(k.agentsKilled>0||k.receivedDamage.known()&&k.receivedDamage.get()>=self.getMaxHealth()*.25))return 2;
        return 1;
    }
    private long goUntil;
    public boolean regroup(Entity enemy,long now){
        if(!com.rlclones.clone.CloneManager.fleeAllowed()||enemy==stageEnemy&&now<goUntil&&goUntil-now<=200)return false; // (no falling back when running is switched off; and once enough, no second thoughts)
        if(now>=stageCheck||stageEnemy!=enemy){stageEnemy=enemy;stageCheck=now+5;required=required(enemy);ready=0;rallyGoal=null;
            if(required<=1)return false;
            for(Player p:self.level().players())if(p instanceof ClonePlayer c&&c.isAiEnabled()&&Senses.isAllyOf(c,self)&&c.getHealth()>=c.getMaxHealth()*.5&&c.distanceToSqr(enemy)<26*26/* (they gather where they first meet it, 24 blocks off: counted from 16 they never were enough) */&&c.controller().option()!=com.rlclones.ai.strategy.Option.FLEE&&c.controller().forcedOption!=com.rlclones.ai.strategy.Option.FLEE&&supporting(c,enemy)
                    &&(c==self||c.controller().option()==com.rlclones.ai.strategy.Option.FIGHT||c.controller().defense().marked(enemy,now)||c.controller().defense().visible(now)==enemy)){if(++ready>=required)break;}
        }
        if(required<=1)return false;
        if(ready>=required){goUntil=now+200;return false;}
        if(motor.stuckCount()>=2){debug="rally blocked: defend in place";return false;}
        if(motor.stuckCount()>0)motor.holdJumps();
        double gap=Senses.gap(self,enemy);
        // Ranged allies still contribute fire from a safe distance while the melee line assembles.
        if(Equipment.rangedSlot(self)>=0&&gap>=6)return false;
        if(gap>=14&&!(enemy instanceof Mob m&&m.getTarget()==self)){ // far enough: here, with our eyes on it (backing off they lost sight of it, forgot it, came again and never were enough)
            motor.stop();motor.lookAt(enemy);regroups++;debug="waits "+ready+"/"+required;return true;
        }
        if(rallyGoal!=null){motor.navigate(rallyGoal,1,true);regroups++;return true;}
        Vec3 away=self.position().subtract(enemy.position()).multiply(1,0,1).normalize();
        if(away.lengthSqr()<.01)away=self.getLookAngle().multiply(1,0,1).normalize().scale(-1);
        Player ally=null;double nearest=24*24;
        for(Player p:self.level().players())if(p!=self&&p instanceof ClonePlayer c&&c.isAiEnabled()&&Senses.isAllyOf(p,self)&&p.getHealth()>=p.getMaxHealth()*.5&&p.distanceToSqr(self)<nearest){nearest=p.distanceToSqr(self);ally=p;}
        Vec3 goal=ally!=null&&ally.distanceTo(enemy)>self.distanceTo(enemy)+1?ally.position():self.position().add(away.scale(6));
        rallyGoal=goal;motor.navigate(goal,1,true);regroups++;debug="rally "+ready+"/"+required;return true;
    }
    public void joined(){joins++;}
    public String report(){return "近隣防衛: 通知="+alerts+" 参戦="+joins+" 合流="+regroups+" "+debug+" "+rescueRoute.report();}
}
