package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * {@code level.clip(... Fluid.NONE ...)} with the same answer for less: no fluid is looked up (NONE never hits one), air is passed without building
 * its empty shape, and the chunk is looked up when the ray enters it, not twice for every block. Read live, nothing is kept between rays.
 */
public final class Sight {
    private Sight() {
    }

    public static BlockHitResult clip(Level level, Vec3 from, Vec3 to, ClipContext.Block shape, Entity viewer) {
        var walk = new Object() {
            LevelChunk chunk;
            int x, z;
        };
        return BlockGetter.traverseBlocks(from, to, new ClipContext(from, to, shape, ClipContext.Fluid.NONE, viewer), (ctx, pos) -> {
            if (level.isOutsideBuildHeight(pos)) {
                return null; // void air
            }
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            if (walk.chunk == null || walk.x != x || walk.z != z) {
                walk.chunk = level.getChunk(x, z);
                walk.x = x;
                walk.z = z;
            }
            BlockState state = walk.chunk.getBlockState(pos);
            return state.isAir() ? null : level.clipWithInteractionOverride(from, to, pos, ctx.getBlockShape(state, level, pos), state);
        }, ctx -> {
            Vec3 d = from.subtract(to);
            return BlockHitResult.miss(to, Direction.getNearest(d.x, d.y, d.z), BlockPos.containing(to));
        });
    }
}
