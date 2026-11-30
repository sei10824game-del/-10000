#!/usr/bin/env python3
"""Allow additional ranged specials without expanding the persisted combat action enum."""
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
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    sp=src/"ai/Specials.java"
    if a.variant=="candidate":
        patch(sp,"    private static Part part(Player p, int slot) {\n        java.util.List<Part> list = new java.util.ArrayList<>();","    private static java.util.List<Part> parts(Player p) {\n        java.util.List<Part> list = new java.util.ArrayList<>();")
        patch(sp,"        return slot < list.size() ? list.get(slot) : null;\n    }","""        return list;
    }

    private static Part part(Player p,int slot) {
        var list=parts(p);
        return slot >= 0 && slot < list.size() ? list.get(slot) : null;
    }

    /** An extra special is a stable choice for one combat action, not a new Q-table column. */
    public record Extra(int slot, java.util.UUID body, int inner) {}
    public static Extra readyExtra(Player p, Entity target) {
        var list=parts(p);
        for (int i=2; i<list.size(); i++) {
            Part pt=list.get(i);
            if (readyPart(p,target,i,pt)) return new Extra(i,pt.body().getUUID(),pt.inner());
        }
        return null;
    }
    public static int actExtra(com.rlclones.clone.ClonePlayer p, Entity target, Extra extra) {
        if (extra==null) return NO;
        Part pt=part(p,extra.slot());
        if (pt==null || !pt.body().getUUID().equals(extra.body()) || pt.inner()!=extra.inner()) return NO;
        return act(p,target,extra.slot());
    }""")
        patch(sp,"        Part pt = part(soul, slot);\n        Mob b = pt == null ? null : pt.body();\n        String kind = b == null ? null : kind(b, pt.inner());","""        return readyPart(soul,target,slot,part(soul,slot));
    }
    private static boolean readyPart(Player soul, Entity target, int slot, Part pt) {
        Mob b = pt == null ? null : pt.body();
        String kind = b == null ? null : kind(b, pt.inner());""")
        patch(sp,"CHARGES.containsKey(b.getUUID()) || CloneMobs.isBorrowed(b) || available(soul, slot)","CHARGES.containsKey(b.getUUID()) || CloneMobs.isBorrowed(b) || soul.level().getGameTime() >= b.getPersistentData().getLong(key(slot))")
        cc=src/"ai/CloneController.java"
        patch(cc,"    private void combatTick() {","    private Specials.Extra extraSpecial;\n\n    private void combatTick() {")
        patch(cc,"            CombatAction prev = action;\n            CombatAction free = freeHit();","            CombatAction prev = action;\n            extraSpecial = null;\n            CombatAction free = freeHit();")
        patch(cc,"            CombatAction pick = forcedAction != null ? forcedAction","""            if (free == null && forcedAction == null) {
                var extra = Specials.readyExtra(self,target);
                if (extra != null && random.nextFloat() < 0.7f) {
                    extraSpecial=extra;
                    mask |= CombatAction.SPECIAL.bit();
                    free=CombatAction.SPECIAL;
                }
            }
            CombatAction pick = forcedAction != null ? forcedAction""")
        patch(cc,"            action = CombatAction.VALUES[a];\n            combatState = s;","            action = CombatAction.VALUES[a];\n            if (action != CombatAction.SPECIAL) extraSpecial = null;\n            combatState = s;")
        patch(cc,"                int sp = Specials.act(self, t, action == CombatAction.SPECIAL ? 0 : 1);","""                int sp = extraSpecial != null && action == CombatAction.SPECIAL
                        ? Specials.actExtra(self,t,extraSpecial)
                        : Specials.act(self, t, action == CombatAction.SPECIAL ? 0 : 1);""")
    else:
        patch(sp,"    private static String key(int slot) {","""    public record Extra(int slot, java.util.UUID body, int inner) {}
    public static Extra readyExtra(Player p, Entity target) { return null; }
    public static int actExtra(com.rlclones.clone.ClonePlayer p, Entity target, Extra extra) { return NO; }

    private static String key(int slot) {""")
    tests=src/"gametest/CloneGameTests.java"
    marker="    private static ClonePlayer clone(GameTestHelper h, double x, double z, float yaw, boolean ai) {"
    method="""    public static void thirdChimeraSpecialIsSelectable(GameTestHelper h) {
        var body=com.rlclones.clone.CloneMobs.summonChimera(null,h.getLevel(),
                java.util.List.of(EntityType.CREEPER,EntityType.ENDERMAN,EntityType.BLAZE),
                h.absoluteVec(new Vec3(4.5,2,7.5)));
        var soul=com.rlclones.clone.CloneMobs.soulOf(body);
        h.assertTrue(soul != null, "chimera soul");
        soul.setAiEnabled(false);
        var enemy=h.spawn(EntityType.HUSK,new Vec3(10.5,2,7.5));
        var special=com.rlclones.ai.Specials.readyExtra(soul,enemy);
        h.assertTrue(special != null && special.slot()==2, "third special is selectable");
        h.assertTrue(com.rlclones.ai.Specials.actExtra(soul,enemy,special)==com.rlclones.ai.Specials.DONE, "third special fires");
        h.assertTrue(!com.rlclones.ai.Specials.available(soul,2), "third special cooldown");
        h.assertTrue(com.rlclones.ai.Specials.available(soul,0) && com.rlclones.ai.Specials.available(soul,1), "other abilities remain available");
        h.assertTrue(com.rlclones.ai.Specials.readyExtra(soul,enemy)==null, "cooldown prevents extra repeat");
        finish(h,soul);
        h.succeed();
    }

"""
    patch(tests,marker,method+marker)
    ns="rlclones_extra_special"
    (src/"gametest/ExtraSpecialProbe.java").write_text(f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("{ns}")
@PrefixGameTestTemplate(false)
public final class ExtraSpecialProbe {{
    @GameTest(template="arena", timeoutTicks=100, batch="extra-special")
    public static void thirdSpecial(GameTestHelper h) {{ CloneGameTests.thirdChimeraSpecialIsSelectable(h); }}
}}
""",encoding="utf-8")
    data=a.root/"src/main/resources/data"
    dest=data/ns/"structures/arena.nbt"
    dest.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(data/"rlclones/structures/arena.nbt",dest)
if __name__=="__main__":main()
