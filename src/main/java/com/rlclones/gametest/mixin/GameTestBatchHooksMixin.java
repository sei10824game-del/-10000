package com.rlclones.gametest.mixin;

import net.minecraft.gametest.framework.GameTestRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Development only: the repeats {@link GameTestSelectionMixin} makes ("batch#2") use the before/after hooks of the batch they copy. */
@Mixin(GameTestRegistry.class)
public abstract class GameTestBatchHooksMixin {
    @ModifyVariable(method = {"getBeforeBatchFunction", "getAfterBatchFunction"}, at = @At("HEAD"), argsOnly = true)
    private static String rlclones$original(String batch) {
        return batch.replaceAll("#\\d+$", "");
    }
}
