package com.rlclones.mixin;

import com.rlclones.ai.util.TickingCells;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Three blocks of each section are drawn every tick to grow or spread, and nearly all are stone or air: with chunks loaded round hundreds of clones, fetching those from
 * memory was 8 % of the tick. A section that stays keeps one bit for each block that can; what grows, and when, is as before.
 */
@Mixin(LevelChunkSection.class)
public abstract class TickingCellsMixin implements TickingCells {
    /** 4096 bits, y z x; null: not looked through yet. */
    @Unique
    private long[] rlclones$cells;
    @Unique
    private int rlclones$draws;
    /** One bit for each 4x4x4 of them with any in it: kept in the section itself, which is at hand already, so that most draws end without going to memory at all. */
    @Unique
    private long rlclones$cubes;

    @Shadow
    public abstract BlockState getBlockState(int x, int y, int z);

    @Unique
    private static boolean rlclones$ticks(BlockState state) {
        return state.isRandomlyTicking() || state.getFluidState().isRandomlyTicking();
    }

    @Unique
    private static long rlclones$cube(int x, int y, int z) {
        return 1L << (y >> 2 << 4 | z >> 2 << 2 | x >> 2);
    }

    @Override
    public boolean rlclones$mayTick(int x, int y, int z) {
        if (rlclones$draws < LOOKED_THROUGH_AFTER) {
            if (++rlclones$draws < LOOKED_THROUGH_AFTER) {
                return true;
            }
            long[] cells = new long[64];
            long cubes = 0;
            for (int i = 0; i < 4096; i++) {
                if (rlclones$ticks(getBlockState(i & 15, i >> 8, i >> 4 & 15))) {
                    cells[i >> 6] |= 1L << i;
                    cubes |= rlclones$cube(i & 15, i >> 8, i >> 4 & 15);
                }
            }
            rlclones$cubes = cubes;
            rlclones$cells = cells;
        }
        if ((rlclones$cubes & rlclones$cube(x, y, z)) == 0) {
            return false;
        }
        int i = y << 8 | z << 4 | x;
        return (rlclones$cells[i >> 6] & 1L << i) != 0;
    }

    @Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("HEAD"))
    private void rlclones$placed(int x, int y, int z, BlockState state, boolean lock, CallbackInfoReturnable<BlockState> cir) {
        long[] cells = rlclones$cells;
        if (cells != null) {
            int i = y << 8 | z << 4 | x;
            if (rlclones$ticks(state)) {
                cells[i >> 6] |= 1L << i;
                rlclones$cubes |= rlclones$cube(x, y, z);
            } else {
                cells[i >> 6] &= ~(1L << i);
            }
        }
    }

    @Inject(method = "recalcBlockCounts", at = @At("HEAD"))
    private void rlclones$anew(CallbackInfo ci) {
        rlclones$cells = null;
        rlclones$draws = 0;
    }
}
