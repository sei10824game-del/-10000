package com.rlclones.ai.civilization;

import com.rlclones.ai.FoodAid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** Real nearby chest-menu transfers; never manufacture cargo or touch a different open menu. */
public final class SettlementProvisions {
    private SettlementProvisions(){}
    public static int foodIn(Container chest){
        int total=0;
        for(int i=0;i<chest.getContainerSize();i++){
            var stack=chest.getItem(i);
            if(FoodAid.goodFood(stack))total+=stack.getCount();
        }
        return total;
    }
    public static int deposit(ServerPlayer player,ChestBlockEntity chest,int target){
        if(player.isCreative()||!(player.containerMenu instanceof ChestMenu menu)||menu.getContainer()!=chest
                ||!menu.stillValid(player)||chest.getLevel()!=player.level())return 0;
        int remaining=Math.min(Math.max(0,target-foodIn(chest)),Math.max(0,FoodAid.foodItems(player)-FoodAid.RESERVE));
        int moved=0;
        for(var source:player.getInventory().items){
            if(remaining<=0)break;
            if(!FoodAid.goodFood(source))continue;
            for(var slot:menu.slots){
                if(remaining<=0||source.isEmpty())break;
                if(slot.container!=chest)continue;
                int amount=Math.min(remaining,source.getCount());
                ItemStack offered=source.copy();offered.setCount(amount);
                ItemStack leftover=slot.safeInsert(offered);
                int accepted=amount-leftover.getCount();
                if(accepted>0){
                    source.shrink(accepted);remaining-=accepted;moved+=accepted;
                }
            }
        }
        if(moved>0){player.getInventory().setChanged();chest.setChanged();menu.broadcastChanges();}
        return moved;
    }
}
