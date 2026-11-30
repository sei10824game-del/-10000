#!/usr/bin/env python3
"""Probe natural projectile hits and scoped direct ability damage; no production source changes."""
import argparse
from pathlib import Path
import shutil

def patch(path,old,new):
    s=path.read_text(encoding="utf-8")
    if s.count(old)!=1: raise RuntimeError("Unexpected anchor: "+old)
    path.write_text(s.replace(old,new,1),encoding="utf-8")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--case",choices=["fireball","sonic","beam"],required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    if a.variant=="candidate":
        f=src/"ai/SpecialAttribution.java"
        patch(f,"    public static void observe(Entity direct,Entity credited,LivingEntity victim,float damage){","""    private record DirectCast(ClonePlayer soul,Mob body,LivingEntity victim,String kind) {}
    private static final ThreadLocal<DirectCast> DIRECT=new ThreadLocal<>();
    public static boolean directHit(ClonePlayer soul,Mob body,LivingEntity victim,String kind,net.minecraft.world.damagesource.DamageSource source,float damage) {
        DirectCast previous=DIRECT.get();
        DIRECT.set(new DirectCast(soul,body,victim,kind));
        try { return victim.hurt(source,damage); }
        finally { if(previous==null)DIRECT.remove();else DIRECT.set(previous); }
    }
    public static void observe(Entity direct,Entity credited,LivingEntity victim,float damage){""")
        patch(f,"        var data=direct.getPersistentData();","""        DirectCast cast=DIRECT.get();
        if(cast!=null&&cast.soul()==soul&&cast.body()==direct&&cast.victim()==victim&&Senses.isHostileTo(victim,soul)){
            soul.getCloneBrain().specialExperience.record(key(cast.body(),cast.kind()),Perception.typeId(victim),damage);
            return;
        }
        var data=direct.getPersistentData();""")
        f=src/"ai/Specials.java"
        patch(f,"                t.hurt(b.damageSources().indirectMagic(b, b), f);","                SpecialAttribution.directHit(soul,b,t,kind,b.damageSources().indirectMagic(b,b),f);")
        patch(f,"                t.hurt(b.damageSources().mobAttack(b), (float) b.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));","                SpecialAttribution.directHit(soul,b,t,kind,b.damageSources().mobAttack(b),(float)b.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));")
        patch(f,"                t.hurt(b.damageSources().sonicBoom(b), 10f);","                SpecialAttribution.directHit(soul,b,t,kind,b.damageSources().sonicBoom(b),10f);")
    tests=src/"gametest/CloneGameTests.java"
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    methods="""    public static void naturalSpecialEvidence(GameTestHelper h) {
        holdUpTheCeiling(h);
        var body=com.rlclones.clone.CloneMobs.summon(null,h.getLevel(),EntityType.BLAZE,h.absoluteVec(new Vec3(4.5,2,7.5)));
        var soul=com.rlclones.clone.CloneMobs.soulOf(body);
        h.assertTrue(soul!=null,"linked blaze");
        cleanUpOnFailure(h,soul);soul.setAiEnabled(false);
        var enemy=h.spawn(EntityType.HUSK,new Vec3(9.5,2,7.5));
        enemy.setNoAi(true);
        String key=com.rlclones.ai.SpecialAttribution.key(body,"fireball"), type=com.rlclones.ai.Perception.typeId(enemy);
        h.assertTrue(com.rlclones.ai.Specials.use(soul,enemy,0),"real fireball launched");
        h.succeedWhen(()->{
            h.assertTrue(soul.getCloneBrain().specialExperience.hits(key,type)>0,"natural fireball impact evidence; hp="+enemy.getHealth());
            finish(h,soul);
        });
    }

    public static void scopedSpecialEvidence(GameTestHelper h,boolean sonic) {
        holdUpTheCeiling(h);
        var body=com.rlclones.clone.CloneMobs.summon(null,h.getLevel(),sonic?EntityType.WARDEN:EntityType.ELDER_GUARDIAN,h.absoluteVec(new Vec3(4.5,2,7.5)));
        var soul=com.rlclones.clone.CloneMobs.soulOf(body);
        h.assertTrue(soul!=null,"linked charging body");
        cleanUpOnFailure(h,soul);soul.setAiEnabled(false);
        var enemy=h.spawn(EntityType.HUSK,new Vec3(9.5,2,7.5));enemy.setNoAi(true);
        String key=com.rlclones.ai.SpecialAttribution.key(body,sonic?"sonic":"beam"), type=com.rlclones.ai.Perception.typeId(enemy);
        h.succeedWhen(()->{
            int result=com.rlclones.ai.Specials.act(soul,enemy,0);
            h.assertTrue(soul.getCloneBrain().specialExperience.hits(key,type)>0,"direct ability damage evidence; hp="+enemy.getHealth()+" result="+result);
            int before=soul.getCloneBrain().specialExperience.hits(key,type);
            com.rlclones.ai.SpecialAttribution.observe(body,soul,enemy,5f);
            h.assertTrue(soul.getCloneBrain().specialExperience.hits(key,type)==before,"unscoped melee not attributed");
            finish(h,soul);
        });
    }

"""
    patch(tests,marker,methods+marker)
    ns="rlclones_natural_special"
    call={"fireball":"CloneGameTests.naturalSpecialEvidence(h);","sonic":"CloneGameTests.scopedSpecialEvidence(h,true);","beam":"CloneGameTests.scopedSpecialEvidence(h,false);"}[a.case]
    (src/"gametest/NaturalSpecialProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class NaturalSpecialProbe {{
    @GameTest(template="arena",timeoutTicks=240,batch="natural-special")
    public static void evidence(GameTestHelper h) {{ {call} }}
}}
""",encoding="utf-8")
    data=a.root/"src/main/resources/data"
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)
if __name__=="__main__":main()
