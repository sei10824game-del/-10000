package com.rlclones.mixin;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reading a slot of the main bag: straight from its list. The game walks its list of compartments for it, with a new iterator for each of the 41 slots counted. */
@Mixin(Inventory.class)
public abstract class InventoryReadMixin {
    @Shadow
    @Final
    public NonNullList<ItemStack> items;

    @Inject(method = "getItem", at = @At("HEAD"), cancellable = true)
    private void rlclones$mainBag(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if (slot >= 0 && slot < items.size()) {
            cir.setReturnValue(items.get(slot));
        }
    }
}
