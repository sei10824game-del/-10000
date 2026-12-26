package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.advancements.Advancement;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The advancements that unlock a recipe in the recipe book (nine out of ten of them all, each asked at every change of the bag) mean nothing to a clone:
 * it has no book to look at, and Crafting unlocks what it makes. The real advancements are kept as ever.
 */
@Mixin(PlayerAdvancements.class)
public abstract class CloneRecipeAdvancementMixin {
    @Shadow
    private ServerPlayer player;

    @Inject(method = "registerListeners(Lnet/minecraft/advancements/Advancement;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$noRecipeBook(Advancement advancement, CallbackInfo ci) {
        if (this.player instanceof ClonePlayer && advancement.getId().getPath().startsWith("recipes/")) {
            ci.cancel();
        }
    }
}
