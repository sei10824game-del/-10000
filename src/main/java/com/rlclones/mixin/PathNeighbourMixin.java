package com.rlclones.mixin;

import com.rlclones.ai.util.QuietBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Half of a path search is asking all 26 neighbours of every cell for fire, water and thorns. With nothing but quiet blocks around, the answer is known: the cell stays what it is. */
@Mixin(WalkNodeEvaluator.class)
public abstract class PathNeighbourMixin {
    @Inject(method = "checkNeighbourBlocks", at = @At("HEAD"), cancellable = true, require = 0)
    private static void rlclones$quietAround(BlockGetter level, BlockPos.MutableBlockPos pos, BlockPathTypes type, CallbackInfoReturnable<BlockPathTypes> cir) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && !QuietBlocks.quiet(level.getBlockState(pos.set(x + dx, y + dy, z + dz)))) {
                        pos.set(x, y, z);
                        return; // (the game's own way, from the start)
                    }
                }
            }
        }
        cir.setReturnValue(type);
    }
}
