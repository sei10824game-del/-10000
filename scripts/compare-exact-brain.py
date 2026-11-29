#!/usr/bin/env python3
"""Run identical fixed-input Brain replay test in two isolated worktrees and compare all checkpoints."""
import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

TEST=Path("src/test/java/com/rlclones/ai/brain/ExactBrainReplayTest.java")
PATTERN=re.compile(r"EXACT-BRAIN step=(\d+) sha256=([0-9a-f]{64})")

def run(repo,revision,out):
    with tempfile.TemporaryDirectory(prefix="brain-replay-") as tmp:
        work=Path(tmp)/"checkout"
        subprocess.run(["git","-C",str(repo),"worktree","add","--detach",str(work),revision],check=True)
        try:
            shutil.copyfile(repo/TEST,work/TEST)
            out.mkdir(parents=True)
            with (out/"console.log").open("w") as stream:
                result=subprocess.run(["bash","./gradlew","--no-daemon","test","--tests","com.rlclones.ai.brain.ExactBrainReplayTest"],
                    cwd=work,stdout=stream,stderr=subprocess.STDOUT,timeout=3600)
            if result.returncode:
                print((out/"console.log").read_text(errors="replace")[-12000:])
                raise RuntimeError("replay test failed")
            report=work/"build/test-results/test/TEST-com.rlclones.ai.brain.ExactBrainReplayTest.xml"
            shutil.copyfile(report,out/"test.xml")
            trace=PATTERN.findall(ET.parse(report).getroot().findtext("system-out") or "")
            if [int(t) for t,_ in trace]!=list(range(250,10001,250)):
                raise RuntimeError("missing replay checkpoints")
            return trace
        finally:
            subprocess.run(["git","-C",str(repo),"worktree","remove","--force",str(work)],check=True)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--baseline",required=True);p.add_argument("--candidate",required=True)
    p.add_argument("--output",type=Path,required=True);args=p.parse_args()
    repo=Path(subprocess.check_output(["git","rev-parse","--show-toplevel"],text=True).strip())
    out=args.output.resolve()
    refs={k:subprocess.check_output(["git","rev-parse",v+"^{commit}"],text=True).strip()
          for k,v in (("baseline",args.baseline),("candidate",args.candidate))}
    a=run(repo,refs["baseline"],out/"baseline")
    b=run(repo,refs["candidate"],out/"candidate")
    first=next((int(x[0]) for x,y in zip(a,b) if x!=y),None)
    report={"refs":refs,"checkpoint_count":len(a),"first_difference_step":first,
            "decision":"fixed_brain_replay_match" if first is None else "fixed_brain_replay_difference",
            "scope":"seeded Brain choices, direct Q update, demonstration, replay and canonical saved NBT; standalone test supplies replay requests and bypasses server scheduling; not world state, engine RNG, perception, or live gameplay"}
    (out/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))
    return int(first is not None)

if __name__=="__main__":raise SystemExit(main())
