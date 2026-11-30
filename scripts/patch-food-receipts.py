#!/usr/bin/env python3
"""Patch a temporary worktree; leave production and existing assertions untouched."""
import argparse
from pathlib import Path
import shutil

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--root",type=Path,required=True)
    a=p.parse_args()
    src=a.root/"src/main/java/com/rlclones/ai/civilization"
    path=src/"CivicWork.java"
    s=path.read_text(encoding="utf-8")
    def replace(old,new):
        nonlocal s
        if s.count(old)!=1: raise RuntimeError("Unexpected source: "+old)
        s=s.replace(old,new,1)
    replace("    private final java.util.Map<UUID, Integer> foodGifts = new java.util.HashMap<>();", """    private final FoodDeliveryReceipts foodReceipts = new FoodDeliveryReceipts();
    private FoodDeliveryReceipts.Delivery activeFoodReceipt;""")
    replace("        resetFoodReceipt();\n        int shortage=", "        resetFoodReceipt();\n        foodReceipts.expire(now());\n        int shortage=")
    replace("""                    if (WorkBoard.FOOD.equals(active.key.item())) {
                        self.controller().foodAid().recordDelivery(recipient.getUUID(), name);
                    } else {
                        self.controller().itemAid().recordDelivery(active.key.item(), name);
                    }""","""                    if (!WorkBoard.FOOD.equals(active.key.item())) {
                        self.controller().itemAid().recordDelivery(active.key.item(), name);
                    }""")
    replace("        motor.stop(); motor.lookAt(recipient);", """        if (WorkBoard.FOOD.equals(active.key.item())) {
            activeFoodReceipt = new FoodDeliveryReceipts.Delivery(recipient.getUUID(), recipient.getGameProfile().getName(), now());
        }
        motor.stop(); motor.lookAt(recipient);""")
    replace("                    foodGifts.put(gift.getUUID(), n);","                    foodReceipts.register(gift.getUUID(), activeFoodReceipt, n);")
    start=s.index("    public void confirmFoodPickup(UUID recipient, UUID gift, ItemStack picked) {")
    end=s.index("    public void cancel() {",start)
    s=s[:start]+"""    public void confirmFoodPickup(UUID recipient, UUID gift, ItemStack picked) {
        if (!FoodAid.goodFood(picked)) return;
        var receipt = foodReceipts.accept(recipient, gift, picked.getCount(), now());
        if (receipt == null) return;
        if (receipt.delivery() == activeFoodReceipt) foodReceived += receipt.accepted();
        if (receipt.first()) {
            self.controller().foodAid().recordDelivery(recipient, receipt.delivery().name);
        }
    }

    private void resetFoodReceipt() {
        // Outstanding physical gifts remain valid if the AI changes tasks.
        activeFoodReceipt = null;
        foodBeforeDrop = foodReceived = 0;
    }

"""+s[end:]
    path.write_text(s,encoding="utf-8")
    shutil.copyfile(Path(__file__).with_name("FoodDeliveryReceipts.java"),src/"FoodDeliveryReceipts.java")
    print("Temporary food receipt candidate prepared",flush=True)
if __name__=="__main__":main()
