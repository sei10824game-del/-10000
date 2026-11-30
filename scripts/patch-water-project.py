#!/usr/bin/env python3
"""Test exclusive water-project filling without disabling emergency bucket use."""
import argparse
from pathlib import Path
def patch(path,old,new):
    s=path.read_text(encoding="utf-8")
    if s.count(old)!=1: raise RuntimeError("Unexpected source anchor: "+old)
    path.write_text(s.replace(old,new,1),encoding="utf-8")
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--case",choices=["mob-peace","water-spring"],required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    if a.case=="water-spring":
        if a.variant=="candidate":
            patch(src/"ai/WaterSource.java","    public boolean hasWork() {", """    public boolean buildingSpring() {
        return site != null && stage > 0;
    }

    public boolean hasWork() {""")
            patch(src/"ai/Consumables.java","        if (!hasWater) {\n            BlockPos water = visibleWaterSource();","""        // The active spring project owns ordinary water filling until it finishes.
        // Emergency bucket handling and milk acquisition are unaffected.
        if (!hasWater && (self.controller() == null || !self.controller().water().buildingSpring())) {
            BlockPos water = visibleWaterSource();""")
            patch(src/"ai/WaterSource.java","        if (spring != null && endless(spring)) {","        if (spring != null && !cells.contains(spring) && endless(spring)) {")
            patch(src/"ai/WaterSource.java","            if (!level().getFluidState(p).isSource()) {","            if (cells.contains(p) || !level().getFluidState(p).isSource()) {")
    else:
        # Keep the ordinary mob alive through both phases so death cannot masquerade as target-selection failure.
        # Identical protection in both variants; original targeting assertions remain unchanged.
        patch(src/"gametest/CloneGameTests.java","        h.runAfterDelay(120, () -> {\n            boolean left = plain.getTarget()", """        plain.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 800, 4));
        h.runAfterDelay(120, () -> {
            boolean left = plain.getTarget()""")
if __name__=="__main__":main()
