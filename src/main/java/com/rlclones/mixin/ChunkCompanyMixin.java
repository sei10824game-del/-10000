package com.rlclones.mixin;

import com.rlclones.clone.ChunkCompany;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Each tick, for each chunk alive, all players are gone through for one that is near. Who was near a chunk a tick ago mostly still is: that one is asked first. */
@Mixin(ChunkMap.class)
public abstract class ChunkCompanyMixin implements ChunkCompany {
    @Shadow
    @Final
    ServerLevel level;
    @Unique
    private final Long2ObjectOpenHashMap<ServerPlayer> rlclones$company = new Long2ObjectOpenHashMap<>();
    @Unique
    private long rlclones$forgetAt;

    @Override
    public ServerPlayer rlclones$near(ChunkPos pos) {
        ServerPlayer last = rlclones$company.get(pos.toLong());
        if (last != null && !last.isRemoved() && last.level() == level && ChunkCompany.near(last, pos)) {
            return last;
        }
        if (level.getGameTime() >= rlclones$forgetAt || level.getGameTime() < rlclones$forgetAt - 1200) {
            rlclones$forgetAt = level.getGameTime() + 1200; // (chunks and players come and go)
            rlclones$company.clear();
        }
        for (ServerPlayer p : level.players()) {
            if (ChunkCompany.near(p, pos)) {
                rlclones$company.put(pos.toLong(), p);
                return p;
            }
        }
        return null;
    }

    @Inject(method = "anyPlayerCloseEnoughForSpawning", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$anyone(ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(((ChunkMap) (Object) this).getDistanceManager().hasPlayersNearby(pos.toLong()) && rlclones$near(pos) != null);
    }
}
