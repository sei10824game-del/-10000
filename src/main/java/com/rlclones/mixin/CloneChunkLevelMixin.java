package com.rlclones.mixin;

import com.rlclones.clone.ChunkReach;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Two trackers ask how far a chunk is from the next player: one loads chunks, the other (up to 8 chunks) says where mobs may spawn.
 * A clone counts as one that is further off, so that it reaches less far ({@link CloneTicketMixin}); a human in the chunk makes it a human's.
 */
@Mixin(targets = "net.minecraft.server.level.DistanceManager$FixedPlayerDistanceChunkTracker")
public abstract class CloneChunkLevelMixin {
    @Shadow @Final protected int maxDistance;
    @Shadow @Final DistanceManager this$0;

    @Inject(method = "getLevelFromSource", at = @At("RETURN"), cancellable = true)
    private void rlclones$clonesReachLess(long chunk, CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValueI() != 0) {
            return;
        }
        int alive = 0;
        for (ServerPlayer p : ((PlayersPerChunk) this$0).rlclones$playersPerChunk().get(chunk)) {
            if (!(p instanceof ClonePlayer c)) {
                return;
            }
            alive = Math.max(alive, c.chunkTicket);
        }
        cir.setReturnValue(maxDistance > 8 ? ((ChunkReach) this$0).rlclones$loadLevel(alive) : Math.max(0, 8 - alive));
    }
}
