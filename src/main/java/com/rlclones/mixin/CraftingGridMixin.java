package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With each thing put into a crafting grid the game looks through every recipe there is - thousands with a few mods. A clone that lays out a recipe knows which:
 * until that one is complete there is nothing to be had. Once it is, the game finds the result as for anyone.
 */
@Mixin(CraftingMenu.class)
public abstract class CraftingGridMixin {
    @Inject(method = "slotChangedCraftingGrid", at = @At("HEAD"), cancellable = true, require = 0)
    private static void rlclones$notYet(AbstractContainerMenu menu, Level level, Player player, CraftingContainer grid, ResultContainer result, CallbackInfo ci) {
        if (player instanceof ClonePlayer clone && clone.controller() != null && clone.controller().crafting().laying() != null
                && !clone.controller().crafting().laying().matches(grid, level)) {
            result.setItem(0, ItemStack.EMPTY);
            ci.cancel();
        }
    }
}
