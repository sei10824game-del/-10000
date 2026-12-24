package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin {
    /** A clone draws nothing: it is never among an entity's viewers (see {@link CloneViewerMixin}). */
    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void rlclones$notForClones(ServerPlayer viewer, CallbackInfo ci) {
        if (viewer instanceof ClonePlayer) {
            ci.cancel();
        }
    }

    /** No stream pipeline for the overwhelmingly common empty passenger list; mounted entities stay vanilla. */
    @Redirect(method = "getEffectiveRange", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getIndirectPassengers()Ljava/lang/Iterable;"))
    private Iterable<Entity> rlclones$skipEmptyPassengerTraversal(Entity entity) {
        return entity.getPassengers().isEmpty() ? java.util.Collections.emptyList() : entity.getIndirectPassengers();
    }
}
