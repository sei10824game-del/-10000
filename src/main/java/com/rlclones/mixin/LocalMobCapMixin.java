package com.rlclones.mixin;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every tick each mob is counted for each player near it, though the counts of a kind are asked for only when that kind may spawn: animals once in 400 ticks.
 * With hundreds of clones among the animals it was a tenth of the tick. A kind is counted when somebody asks for it (the answers are the same).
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

    @Inject(method = "canSpawn", at = @At("HEAD"))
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
    }
}
