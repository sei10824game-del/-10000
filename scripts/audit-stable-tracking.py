#!/usr/bin/env python3
"""Audit predicted unchanged tracking pairs while all vanilla tracking still executes."""
import argparse
import importlib.util
import os
import re
from pathlib import Path

spec = importlib.util.spec_from_file_location("population", Path(__file__).with_name("compare-population.py"))
pop = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pop)
original = pop.instrument

def instrument(work):
    original(work)
    source = work / pop.SOURCE
    text = source.read_text(encoding="utf-8")
    anchor = '                    RLClones.LOGGER.info("SOAK-PROF {}", com.rlclones.ai.Prof.report());'
    if text.count(anchor) != 1:
        raise RuntimeError("Unexpected soak report anchor")
    source.write_text(text.replace(anchor, '                    com.rlclones.clone.StableTrackingAudit.report();\n' + anchor, 1), encoding="utf-8")

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--revision", required=True)
    p.add_argument("--count", type=int, choices=[300, 400], required=True)
    p.add_argument("--output", type=Path, required=True)
    a = p.parse_args()
    os.environ["JAVA_TOOL_OPTIONS"] = os.environ.get("JAVA_TOOL_OPTIONS", "") + " -Drlclones.auditStableTracking=true"
    repo = Path(pop.git(Path.cwd(), "rev-parse", "--show-toplevel"))
    sha = pop.git(repo, "rev-parse", "--verify", a.revision + "^{commit}")
    pop.instrument = instrument
    result = pop.run_one(repo, sha, a.output, a.count, 2400, "rlclones", 3600)
    log = (a.output / "latest.log").read_text(encoding="utf-8", errors="replace")
    rows = re.findall(r"DIRECT-TRACKING checked=(\d+) eligible=(\d+) transitions=(\d+) mismatches=(\d+)", log)
    if len(rows) != 1 or int(rows[0][1]) <= 0 or int(rows[0][2]) <= 0 or int(rows[0][3]) != 0 or result["errors"] != 0:
        raise RuntimeError("Tracking audit failed or did not exercise eligible pairs")
    print("Direct tracking shadow audit:", rows[0])

if __name__ == "__main__":
    main()
