#!/usr/bin/env python3
"""Run one unmodified gameplay assertion in a fresh isolated GameTest namespace."""
import argparse
import re
import shutil
from pathlib import Path

TESTS = {
    "mob-peace": ("plainMobsAttackCloneMobsUnlessAtPeace", 400),
    "water-spring": ("bringsWaterHomeAndMakesASpring", 3600),
    "normal-water": ("fillsEmptyBucketWithWater", 300),
    "fall-water": ("waterBucketBreaksALongFall", 400),
    "fire-water": ("waterBucketPutsOutFire", 300),
    "milk": ("milkCuresPoison", 200),
    "physical-bow": ("alliedPhysicalBodyBlocksProjectile", 100),
    "bow-switch": ("takesTheBowWhenAFriendBlocksTheCrossbow", 600),
    "chimera-extra": ("thirdChimeraSpecialIsSelectable", 100),
    "chimera-auto": ("chimeraAutomaticallySelectsExtraSpecial", 400),
    "special-evidence": ("specialDamageEvidenceIsAttributed", 100),
    "mining": ("cloneMinesLikePlayer", 400),
    "food-aid": ("asksForFoodAndAFriendBringsSome", 1600),
    "child-food": ("parentsFeedTheirChildFirst", 1600),
    "corner-combat": ("fightsWhenCorneredInsteadOfHoppingAtWalls", 600),
}
NAMESPACE = "rlclones_isolated_failure"

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--case", choices=TESTS, required=True)
    args = parser.parse_args()
    method, timeout = TESTS[args.case]
    src = args.root / "src/main/java/com/rlclones/gametest"
    text = (src / "CloneGameTests.java").read_text(encoding="utf-8")
    expected = r"@GameTest\(template = ARENA, timeoutTicks = " + str(timeout) + r"(?:, [^\n]*)?\)\s+public static void " + method + r"\(GameTestHelper h\)"
    if len(re.findall(expected, text)) != 1:
        raise RuntimeError("Original annotation or method has changed; inspect before executing")
    wrapper = f"""package com.rlclones.gametest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("{NAMESPACE}")
@PrefixGameTestTemplate(false)
public final class IsolatedFailureProbe {{
    @GameTest(template = "arena", timeoutTicks = {timeout}, batch = "isolated")
    public static void {method}(GameTestHelper h) {{
        CloneGameTests.{method}(h);
    }}
}}
"""
    (src / "IsolatedFailureProbe.java").write_text(wrapper, encoding="utf-8")
    data = args.root / "src/main/resources/data"
    dest = data / NAMESPACE / "structures/arena.nbt"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(data / "rlclones/structures/arena.nbt", dest)
    print(f"Prepared original assertion {method} with original timeout {timeout}", flush=True)

if __name__ == "__main__":
    main()
