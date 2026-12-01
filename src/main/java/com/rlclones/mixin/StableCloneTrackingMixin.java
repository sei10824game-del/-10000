package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import com.rlclones.clone.StableTrackingAudit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerEntity;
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
 * Experimental single-pass equivalent for exact clone-to-clone tracking.
 * Preserve the original pairing methods and set mutations on every transition.
 * Real players, other entity classes and mounted entities fall back to vanilla.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class StableCloneTrackingMixin {
    @Shadow @Final Entity entity;
    @Shadow @Final private int range;
    @Shadow @Final private ServerEntity serverEntity;
    @Shadow @Final private Set<ServerPlayerConnection> seenBy;
    @Shadow private int scaledRange(int blocks) { throw new AssertionError(); }

    @Unique
    private int rlclones$expected(ServerPlayer viewer) {
        if (viewer == entity || entity.getClass() != ClonePlayer.class || viewer.getClass() != ClonePlayer.class
                || viewer.connection == null || entity.level() != viewer.level()
                || entity.isRemoved() || viewer.isRemoved()
                || entity.isPassenger() || viewer.isPassenger()
                || !entity.getPassengers().isEmpty() || !viewer.getPassengers().isEmpty()) return -1;
        int view = ((ChunkMapDistanceAccessor) viewer.serverLevel().getChunkSource().chunkMap).rlclones$viewDistance();
        double effective = Math.min(scaledRange(range), view * 16);
        double x = viewer.position().x - entity.position().x;
        double z = viewer.position().z - entity.position().z;
        boolean expected = x*x + z*z <= effective*effective && entity.broadcastToPlayer(viewer);
        return expected ? 1 : 0;
    }

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void rlclones$stableHead(ServerPlayer viewer, CallbackInfo ci) {
        if (!StableTrackingAudit.ENABLED && !StableTrackingAudit.AUDIT) return;
        int expected = rlclones$expected(viewer);
        if (StableTrackingAudit.AUDIT) {
            StableTrackingAudit.enter(seenBy, viewer, entity, expected);
        } else if (expected >= 0) {
            // The exact mapped method uses Set.add/remove and the same pairing
            // calls. Never recompute the vanilla predicate on a transition.
            if (expected == 1) {
                if (seenBy.add(viewer.connection)) serverEntity.addPairing(viewer);
            } else {
                if (seenBy.remove(viewer.connection)) serverEntity.removePairing(viewer);
            }
            ci.cancel();
        }
    }

    @Inject(method = "updatePlayer", at = @At("RETURN"))
    private void rlclones$stableReturn(ServerPlayer viewer, CallbackInfo ci) {
        if (StableTrackingAudit.AUDIT) StableTrackingAudit.exit();
    }
}
