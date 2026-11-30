#!/usr/bin/env python3
"""Temporary positive-hit learning for explicitly spawned special attacks."""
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
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    shutil.copyfile(Path(__file__).with_name("SpecialExperience.java"),src/"ai/brain/SpecialExperience.java")
    shutil.copyfile(Path(__file__).with_name("SpecialAttribution.java"),src/"ai/SpecialAttribution.java")
    b=src/"ai/brain/Brain.java"
    patch(b,"    public final TrialMemory itemTrials = new TrialMemory();","    public final TrialMemory itemTrials = new TrialMemory();\n    public final SpecialExperience specialExperience = new SpecialExperience();")
    patch(b,'tag.put("itemTrials",itemTrials.save());','tag.put("itemTrials",itemTrials.save());tag.put("specialExperience",specialExperience.save());')
    patch(b,'b.itemTrials.merge(TrialMemory.load(tag.getCompound("itemTrials")));','b.itemTrials.merge(TrialMemory.load(tag.getCompound("itemTrials")));b.specialExperience.mergeSaved(tag.getCompound("specialExperience"));')
    patch(b,'itemTrials.merge(b.itemTrials);','itemTrials.merge(b.itemTrials);specialExperience.merge(b.specialExperience);')
    sp=src/"ai/Specials.java"
    patch(sp,"                level.addFreshEntity(fb);","                SpecialAttribution.mark(fb,soul,b,kind);\n                level.addFreshEntity(fb);")
    patch(sp,"                    level.addFreshEntity(f);","                    SpecialAttribution.mark(f,soul,b,kind);\n                    level.addFreshEntity(f);")
    patch(sp,"                    level.addFreshEntity(new EvokerFangs(level, at.x, g.getY(), at.z, (float) Math.atan2(step.z, step.x), i * 2, b));","""                    var fang = new EvokerFangs(level, at.x, g.getY(), at.z, (float) Math.atan2(step.z, step.x), i * 2, b);
                    SpecialAttribution.mark(fang,soul,b,kind);
                    level.addFreshEntity(fang);""")
    patch(src/"event/ServerEvents.java","                c.onDealtDamage(victim, amount);","                c.onDealtDamage(victim, amount);\n                com.rlclones.ai.SpecialAttribution.observe(event.getSource().getDirectEntity(),attacker,victim,amount);")
    tests=src/"gametest/CloneGameTests.java"
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    method="""    public static void specialDamageEvidenceIsAttributed(GameTestHelper h) {
        holdUpTheCeiling(h);
        var body=com.rlclones.clone.CloneMobs.summon(null,h.getLevel(),EntityType.BLAZE,h.absoluteVec(new Vec3(4.5,2,7.5)));
        var soul=com.rlclones.clone.CloneMobs.soulOf(body);
        h.assertTrue(soul!=null,"linked blaze");
        cleanUpOnFailure(h,soul);
        soul.setAiEnabled(false);
        var enemy=h.spawn(EntityType.HUSK,new Vec3(10.5,2,7.5));
        enemy.setNoAi(true);
        String key=com.rlclones.ai.SpecialAttribution.key(body,"fireball");
        String type=com.rlclones.ai.Perception.typeId(enemy);
        var brain=soul.getCloneBrain();
        h.assertTrue(com.rlclones.ai.Specials.use(soul,enemy,0),"fireballs fired");
        var balls=h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.projectile.SmallFireball.class,body.getBoundingBox().inflate(8),p->p.getOwner()==body);
        h.assertTrue(!balls.isEmpty(),"actual marked projectile created");
        var projectile=balls.get(0);
        // A real damage event with the actual fired projectile; avoid flaky ballistic collision timing.
        enemy.hurt(enemy.damageSources().indirectMagic(projectile,body),4f);
        h.assertTrue(brain.specialExperience.hits(key,type)==1,"confirmed special damage recorded once");
        h.assertTrue(brain.specialExperience.mean(key,type)>0,"positive damage measured");
        var restored=Brain.load(brain.save());
        h.assertTrue(restored.specialExperience.hits(key,type)==1,"evidence survives brain save");
        var unrelated=new net.minecraft.world.entity.projectile.SmallFireball(h.getLevel(),body,1,0,0);
        com.rlclones.ai.SpecialAttribution.observe(unrelated,soul,enemy,9);
        h.assertTrue(brain.specialExperience.hits(key,type)==1,"untagged projectile ignored");
        var friend=clone(h,7.5,10.5,0f,false);
        friend.setCloneTeam(soul.cloneTeam());
        com.rlclones.ai.SpecialAttribution.observe(projectile,soul,friend,9);
        h.assertTrue(brain.specialExperience.hits(key,com.rlclones.ai.Perception.typeId(friend))==0,"ally damage is not success");
        finish(h,soul,friend);
        h.succeed();
    }

"""
    patch(tests,marker,method+marker)
    ns="rlclones_special_evidence"
    (src/"gametest/SpecialEvidenceProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class SpecialEvidenceProbe {{
    @GameTest(template="arena",timeoutTicks=100,batch="special-evidence")
    public static void evidence(GameTestHelper h) {{ CloneGameTests.specialDamageEvidenceIsAttributed(h); }}
}}
""",encoding="utf-8")
    data=a.root/"src/main/resources/data"
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)
if __name__=="__main__":main()
