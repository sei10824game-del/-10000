package com.rlclones.gametest.mixin;

import com.rlclones.clone.CloneManager;
import net.minecraft.gametest.framework.GameTestBatch;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Development only: clones left over from finished tests are sent home before the next batch (they wandered about, founded bases and answered calls). */
@Mixin(GameTestBatch.class)
public abstract class GameTestLeftoversMixin {
    @Inject(method = "runBeforeBatchFunction", at = @At("HEAD"))
    private void rlclones$clear(ServerLevel level, CallbackInfo ci) {
        CloneManager.get(level.getServer()).removeAll();
    }
}
