#!/usr/bin/env python3
"""Test allied physical clone bodies in existing projectile safety, in disposable worktrees."""
import argparse
from pathlib import Path
import shutil

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    path=src/"ai/RangedBow.java"
    if a.variant=="candidate":
        s=path.read_text(encoding="utf-8")
        old="    private List<? extends net.minecraft.world.entity.player.Player> friends(){return self.level().players().stream().filter(p->p!=self&&p.isAlive()&&Senses.isAllyOf(p,self)).toList();}"
        new="""    private boolean protectedAlly(Entity entity) {
        if (entity == self) return false;
        if (entity instanceof net.minecraft.world.entity.player.Player) return Senses.isAllyOf(entity,self);
        var soul = com.rlclones.clone.CloneMobs.soulOf(entity);
        return soul != null && soul != self && Senses.isAllyOf(soul,self);
    }
    private List<Entity> friends() {
        List<Entity> result = new ArrayList<>();
        for (var p : self.level().players()) {
            if (!protectedAlly(p)) continue;
            result.add(p);
            var body = com.rlclones.clone.CloneMobs.bodyOf(p);
            if (body != null && body.level() == self.level() && body.isAlive()) result.add(body);
        }
        return result;
    }"""
        if s.count(old)!=1: raise RuntimeError("Unexpected friends method")
        s=s.replace(old,new,1)
        for old,new in [("Senses.isAllyOf(hit.getEntity(),self)","protectedAlly(hit.getEntity())"),("Senses.isAllyOf(victim,self)","protectedAlly(victim)")]:
            if s.count(old)!=1: raise RuntimeError("Unexpected impact anchor "+old)
            s=s.replace(old,new,1)
        path.write_text(s,encoding="utf-8")
    tests=src/"gametest/CloneGameTests.java"
    s=tests.read_text(encoding="utf-8")
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    if s.count(marker)!=1: raise RuntimeError("Unexpected test helper")
    method="""    public static void alliedPhysicalBodyBlocksProjectile(GameTestHelper h) {
        ClonePlayer shooter = clone(h, 2.5, 7.5, -90f, false);
        shooter.setCloneTeam("blue-shot");
        var body = com.rlclones.clone.CloneMobs.summon(null, h.getLevel(), EntityType.ZOMBIE, h.absoluteVec(new Vec3(6.5, 2, 7.5)));
        ClonePlayer soul = com.rlclones.clone.CloneMobs.soulOf(body);
        h.assertTrue(soul != null && com.rlclones.clone.CloneMobs.bodyOf(soul) == body, "linked physical body");
        soul.setAiEnabled(false);
        soul.setCloneTeam("blue-shot");
        // Deliberate geometry mismatch: the soul is off the ray, the physical body is on it.
        Vec3 off = h.absoluteVec(new Vec3(6.5, 2, 11.5));
        soul.setPos(off.x, off.y, off.z);
        Vec3 on = h.absoluteVec(new Vec3(6.5, 2, 7.5));
        body.setPos(on.x, on.y, on.z);
        var enemy = h.spawn(EntityType.HUSK, new Vec3(11.5, 2, 7.5));
        var bow = shooter.controller().rangedBow();
        h.assertTrue(bow.friendInLine(enemy,bow.origin()) == body, "ally physical body must block shot");
        soul.setCloneTeam("red-shot");
        h.assertTrue(bow.friendInLine(enemy,bow.origin()) == null, "rival body must not block shot as ally");
        finish(h, shooter, soul);
        h.succeed();
    }

"""
    tests.write_text(s.replace(marker,method+marker,1),encoding="utf-8")
    ns="rlclones_physical_bow"
    (src/"gametest/PhysicalBowProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class PhysicalBowProbe {{
    @GameTest(template="arena", timeoutTicks=100, batch="physical-bow")
    public static void alliedBody(GameTestHelper h) {{ CloneGameTests.alliedPhysicalBodyBlocksProjectile(h); }}
}}
""",encoding="utf-8")
    data=a.root/"src/main/resources/data"
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)

if __name__=="__main__":main()
