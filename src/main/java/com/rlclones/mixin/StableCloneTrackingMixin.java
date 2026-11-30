package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import com.rlclones.clone.StableTrackingAudit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Set;

/**
 * Experimental fast path for unchanged clone-to-clone viewer membership.
 * Never skip the original method on a predicted transition, for real players,
 * for other entity classes or for mounted entities. Explicit opt-in only.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class StableCloneTrackingMixin {
    @Shadow @Final Entity entity;
    @Shadow @Final private int range;
    @Shadow @Final private Set<ServerPlayerConnection> seenBy;
    @Shadow private int scaledRange(int blocks) { throw new AssertionError(); }

    @Unique
    private boolean rlclones$stable(ServerPlayer viewer) {
        if (viewer == entity || entity.getClass() != ClonePlayer.class || viewer.getClass() != ClonePlayer.class
                || viewer.connection == null || entity.level() != viewer.level()
                || entity.isRemoved() || viewer.isRemoved()
                || entity.isPassenger() || viewer.isPassenger()
                || !entity.getPassengers().isEmpty() || !viewer.getPassengers().isEmpty()) return false;
        int view = ((ChunkMapDistanceAccessor) viewer.serverLevel().getChunkSource().chunkMap).rlclones$viewDistance();
        int effective = Math.min(scaledRange(range), (view - 1) * 16);
        if (effective < 0 || effective > 46340) return false;
        double x = viewer.getX() - entity.getX(), z = viewer.getZ() - entity.getZ();
        boolean expected = x*x + z*z <= (double)(effective*effective) && entity.broadcastToPlayer(viewer);
        return expected == seenBy.contains(viewer.connection);
    }

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void rlclones$stableHead(ServerPlayer viewer, CallbackInfo ci) {
        if (!StableTrackingAudit.ENABLED && !StableTrackingAudit.AUDIT) return;
        boolean stable = rlclones$stable(viewer);
        if (StableTrackingAudit.AUDIT) StableTrackingAudit.enter(seenBy, viewer, entity, stable);
        else if (stable) ci.cancel();
    }

    @Inject(method = "updatePlayer", at = @At("RETURN"))
    private void rlclones$stableReturn(ServerPlayer viewer, CallbackInfo ci) {
        if (StableTrackingAudit.AUDIT) StableTrackingAudit.exit();
    }
}
