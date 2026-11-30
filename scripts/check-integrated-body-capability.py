#!/usr/bin/env python3
"""Test optional capability data-pack tags on real Forge entities without external mod dependencies."""
import argparse
from pathlib import Path
import json
import shutil
def patch(path,old,new):
    s=path.read_text(encoding="utf-8")
    if s.count(old)!=1: raise RuntimeError("Unexpected anchor: "+old)
    path.write_text(s.replace(old,new,1),encoding="utf-8")
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    data=a.root/"src/main/resources/data"
    tags=data/"rlclones/tags/entity_types/body"
    tags.mkdir(parents=True,exist_ok=True)
    for tag,values in {
        "water_breathing":["minecraft:cow",{"id":"nonexistent_mod:missing_mob","required":False}],
        "flight":["minecraft:cow"], "no_flight":["minecraft:cow"],
        "native_ai":["minecraft:cow","minecraft:pig"], "no_native_ai":["minecraft:pig"]
    }.items():
        (tags/(tag+".json")).write_text(json.dumps({"replace":False,"values":values}),encoding="utf-8")
    tests=src/"gametest/CloneGameTests.java"
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    method="""    public static void bodyCapabilityDataPack(GameTestHelper h) {
        ClonePlayer normal = clone(h, 2.5, 2.5, 0f, false);
        var cow = com.rlclones.clone.CloneMobs.summon(null,h.getLevel(),EntityType.COW,h.absoluteVec(new Vec3(5.5,2,7.5)));
        var pig = com.rlclones.clone.CloneMobs.summon(null,h.getLevel(),EntityType.PIG,h.absoluteVec(new Vec3(8.5,2,7.5)));
        ClonePlayer cowSoul = com.rlclones.clone.CloneMobs.soulOf(cow);
        ClonePlayer pigSoul = com.rlclones.clone.CloneMobs.soulOf(pig);
        h.assertTrue(cowSoul != null && pigSoul != null, "fixture body links");
        cowSoul.setAiEnabled(false); pigSoul.setAiEnabled(false);
        h.assertTrue(com.rlclones.clone.BodyTraits.of(cow).breathes(), "tagged breathing hint");
        h.assertTrue(!com.rlclones.clone.BodyTraits.of(cow).flies(), "negative flight hint wins");
        h.assertTrue(!com.rlclones.clone.BodyTraits.of(pig).breathes(), "untagged trait unchanged");
        h.assertTrue(com.rlclones.clone.BodyTraits.of(normal).equals(com.rlclones.clone.BodyTraits.PLAYER), "plain clone unchanged");
        h.assertTrue(com.rlclones.ai.Specials.available(cowSoul,0), "native AI opt-in without attack attribute");
        h.assertTrue(!com.rlclones.ai.Specials.available(pigSoul,0), "native AI opt-out wins");
        finish(h,normal,cowSoul,pigSoul);
        h.succeed();
    }

"""
    patch(tests,marker,method+marker)
    ns="rlclones_body_capability"
    (src/"gametest/BodyCapabilityProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class BodyCapabilityProbe {{
    @GameTest(template="arena", timeoutTicks=100, batch="capability")
    public static void bodyCapability(GameTestHelper h) {{ CloneGameTests.bodyCapabilityDataPack(h); }}
}}
""",encoding="utf-8")
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)
if __name__=="__main__":main()
