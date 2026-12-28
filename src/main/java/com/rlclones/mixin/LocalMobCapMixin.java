package com.rlclones.mixin;

import com.rlclones.clone.ChunkCompany;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * Every tick each mob is counted for each player near it, though the counts of a kind are asked for only when that kind may spawn: animals once in 400 ticks.
 * With hundreds of clones among the animals it was a tenth of the tick. A kind is counted when somebody asks for it (the answers are the same).
 * <p>
 * And for each chunk alive all players were gone through for those within 128 blocks, only to learn whether one of them has room for one more: another tenth.
 * Any one will do ({@link ChunkCompany}).
 */
@Mixin(LocalMobCapCalculator.class)
public abstract class LocalMobCapMixin {
    @Unique
    private final LongArrayList[] rlclones$uncounted = new LongArrayList[MobCategory.values().length];
    @Unique
    private boolean rlclones$counting;

    @Shadow
    public abstract void addMob(ChunkPos pos, MobCategory category);

    @Inject(method = "addMob", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$later(ChunkPos pos, MobCategory category, CallbackInfo ci) {
        if (!rlclones$counting) {
            LongArrayList mobs = rlclones$uncounted[category.ordinal()];
            if (mobs == null) {
                rlclones$uncounted[category.ordinal()] = mobs = new LongArrayList();
            }
            mobs.add(pos.toLong());
            ci.cancel();
        }
    }

    @Shadow
    @Final
    private ChunkMap chunkMap;
    @Shadow
    @Final
    private Map<ServerPlayer, ?> playerMobCounts;

    @Inject(method = "canSpawn", at = @At("HEAD"), cancellable = true)
    private void rlclones$count(MobCategory category, ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        LongArrayList mobs = rlclones$uncounted[category.ordinal()];
        if (mobs != null && !mobs.isEmpty()) {
            rlclones$counting = true;
            for (int i = 0; i < mobs.size(); i++) {
                this.addMob(new ChunkPos(mobs.getLong(i)), category);
            }
            rlclones$counting = false;
            mobs.clear();
        }
        if (!chunkMap.getDistanceManager().hasPlayersNearby(pos.toLong())) {
            cir.setReturnValue(false);
            return;
        }
        ServerPlayer near = ((ChunkCompany) chunkMap).rlclones$near(pos);
        if (near == null || rlclones$hasRoom(near, category)) {
            cir.setReturnValue(near != null);
            return;
        }
        for (ServerPlayer p : near.serverLevel().players()) {
            if (ChunkCompany.near(p, pos) && rlclones$hasRoom(p, category)) {
                cir.setReturnValue(true);
                return;
            }
        }
        cir.setReturnValue(false);
    }

    @Unique
    private boolean rlclones$hasRoom(ServerPlayer p, MobCategory category) {
        Object counts = playerMobCounts.get(p);
        return counts == null || ((MobRoom) counts).rlclones$room(category);
    }
}
