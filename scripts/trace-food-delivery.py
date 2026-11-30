#!/usr/bin/env python3
"""Temporary food-delivery trace: no changes to decisions, inventory, or tests."""
import argparse
from pathlib import Path

def patch(path, changes):
    src=path.read_text(encoding="utf-8")
    for old,new in changes:
        if src.count(old)!=1:
            raise RuntimeError(f"Unexpected anchor in {path}: {old!r}")
        src=src.replace(old,new,1)
    path.write_text(src,encoding="utf-8")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--root",type=Path,required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones"
    log="com.rlclones.RLClones.LOGGER.info"
    patch(src/"ai/civilization/CivicWork.java",[
        ("    public boolean begin() {","    public boolean begin() {"),
        ("        resetFoodReceipt();\n        int shortage=",f'''        resetFoodReceipt();
        if (WorkBoard.FOOD.equals(active.key.item())) {log}("FOOD-TRACE begin t={{}} helper={{}} recipient={{}} spare={{}} held={{}} target={{}}", now(), self.getGameProfile().getName(), active.key.requester(), spare(active), count(requester(active),active), active.count);
        int shortage='''),
        ("                    foodGifts.put(gift.getUUID(), n);",f'''                    {log}("FOOD-TRACE drop t={{}} helper={{}} recipient={{}} gift={{}} amount={{}}", now(), self.getGameProfile().getName(), recipient.getGameProfile().getName(), gift.getUUID(), n);
                    foodGifts.put(gift.getUUID(), n);'''),
        ("    public void confirmFoodPickup(UUID recipient, UUID gift, ItemStack picked) {",f'''    public void confirmFoodPickup(UUID recipient, UUID gift, ItemStack picked) {{
        {log}("FOOD-TRACE pickup t={{}} helper={{}} recipient={{}} gift={{}} count={{}} active={{}} dropped={{}} known={{}}", now(), self.getGameProfile().getName(), recipient, gift, picked.getCount(), active == null ? "none" : active.key.item(), dropped, foodGifts.containsKey(gift));'''),
        ("        foodReceived += accepted;",f'''        foodReceived += accepted;
        {log}("FOOD-TRACE accepted t={{}} helper={{}} accepted={{}} received={{}} before={{}} target={{}}", now(), self.getGameProfile().getName(), accepted, foodReceived, foodBeforeDrop, active.count);'''),
        ("    public void cancel() {",f'''    public void cancel() {{
        if (active != null && WorkBoard.FOOD.equals(active.key.item())) {log}("FOOD-TRACE cancel t={{}} helper={{}} recipient={{}} dropped={{}} received={{}} pending={{}} ticks={{}} deliveryTicks={{}}", now(), self.getGameProfile().getName(), active.key.requester(), dropped, foodReceived, foodGifts.size(), ticks, deliveryTicks);'''),
    ])
    patch(src/"ai/FoodAid.java",[
        ("        given++;",f'''        given++;
        {log}("FOOD-TRACE credited t={{}} helper={{}} recipient={{}} count={{}}", self.level().getGameTime(), self.getGameProfile().getName(), name, given);'''),
    ])
    print("Temporary food trace prepared",flush=True)
if __name__=="__main__":main()
