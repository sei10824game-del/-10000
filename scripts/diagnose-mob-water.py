#!/usr/bin/env python3
"""Temporary candidate and diagnostic instrumentation; preserve original assertions."""
import argparse
from pathlib import Path

def patch(path,changes):
    s=path.read_text(encoding="utf-8")
    for old,new in changes:
        if s.count(old)!=1: raise RuntimeError(f"Unexpected anchor in {path}: {old!r}")
        s=s.replace(old,new,1)
    path.write_text(s,encoding="utf-8")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--case",choices=["mob-peace","water-spring"],required=True)
    p.add_argument("--variant",choices=["baseline","candidate"],required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    log="com.rlclones.RLClones.LOGGER.info"
    if a.case=="mob-peace":
        if a.variant=="candidate":
            patch(src/"clone/CloneMobs.java",[
                ("e -> playerSide(e) && soulOf(e) != null));",
                 "e -> playerSide(e) && soulOf(e) != null && (!CloneManager.mobPeace() || !peaceWith(mob, e))));")
            ])
        patch(src/"gametest/CloneGameTests.java",[
            ("            m.setMobPeace(false);\n            h.assertTrue(left,",f'''            {log}("MOB-TRACE before toggle t={{}} bodyAlive={{}} soulAlive={{}} plainAlive={{}} target={{}}", h.getLevel().getGameTime(), body.isAlive(), soul.isAlive(), plain.isAlive(), plain.getTarget());
            m.setMobPeace(false);
            h.assertTrue(left,'''),
            ('            h.assertTrue(plain.getTarget() == body || plain.getTarget() == soul, "hostile again: it goes for the clone zombie");',f'''            h.assertTrue(plain.getTarget() == body || plain.getTarget() == soul, "hostile again: it goes for the clone zombie (bodyAlive=" + body.isAlive() + " soulAlive=" + soul.isAlive() + " plainAlive=" + plain.isAlive() + " distance=" + plain.distanceTo(body) + " target=" + plain.getTarget() + " peace=" + CloneManager.mobPeace() + ")");
            {log}("MOB-TRACE success t={{}} target={{}}", h.getLevel().getGameTime(), plain.getTarget());''')
        ])
    else:
        patch(src/"ai/WaterSource.java",[
            ("                if (hasBucket(self, true)) {\n                    stage = 3;",f'''                if (hasBucket(self, true)) {{
                    {log}("WATER-TRACE already-full t={{}} fills={{}} pours={{}} cells={{}}", level().getGameTime(), bucketsFilled, pours, springs());
                    stage = 3;'''),
            ("                        bucketsFilled++;",f'''                        bucketsFilled++;
                        {log}("WATER-TRACE filled t={{}} fills={{}} source={{}}", level().getGameTime(), bucketsFilled, src);'''),
            ("                        pours++;",f'''                        pours++;
                        {log}("WATER-TRACE poured t={{}} fills={{}} pours={{}} corner={{}} cells={{}}", level().getGameTime(), bucketsFilled, pours, corner, springs());'''),
            ("                springsMade += sources >= 4 ? 1 : 0;",f'''                springsMade += sources >= 4 ? 1 : 0;
                {log}("WATER-TRACE done t={{}} fills={{}} pours={{}} sources={{}} cells={{}}", level().getGameTime(), bucketsFilled, pours, sources, springs());''')
        ])
        patch(src/"gametest/CloneGameTests.java",[
            ('"filled twice at the lake: " + w.bucketsFilled','"filled twice at the lake: " + w.bucketsFilled + " trace=" + w.trace + " debug=" + w.debug')
        ])
if __name__=="__main__":main()
