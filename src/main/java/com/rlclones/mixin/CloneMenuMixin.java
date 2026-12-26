package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Every tick a player's bag is compared slot by slot with what its client was last told. A clone has no client; only the advancements listen to it, and they
 * can wait a quarter of a second. (An open chest is still done every tick.)
 */
@Mixin(ServerPlayer.class)
public abstract class CloneMenuMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;broadcastChanges()V"), require = 0)
    private void rlclones$seldomForClones(AbstractContainerMenu menu) {
        if (!((Object) this instanceof ClonePlayer clone) || clone.tickCount % 5 == 0 || menu != clone.inventoryMenu) {
            menu.broadcastChanges();
        }
    }
}
