package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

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
                walk.chunk = level.getChunkSource().getChunkNow(x, z);
                walk.x = x;
                walk.z = z;
            }
            if (walk.chunk == null) {
                return null; // not made yet: nothing to be seen there (asking for it would stop the server until it is)
            }
            BlockState state = walk.chunk.getBlockState(pos);
            if (state.isAir()) {
                return null;
            }
            VoxelShape body = ctx.getBlockShape(state, level, pos);
            // (a whole block, which is what most rays end on: the shape would build a new list of boxes to say so. The override only turns the face of a hit)
            return body == Shapes.block() && state.getInteractionShape(level, pos).isEmpty() ? clipCube(from, to, pos)
                    : level.clipWithInteractionOverride(from, to, pos, body, state);
        }, ctx -> {
            Vec3 d = from.subtract(to);
            return BlockHitResult.miss(to, Direction.getNearest(d.x, d.y, d.z), BlockPos.containing(to));
        });
    }

    private static final List<AABB> CUBE = List.of(new AABB(0, 0, 0, 1, 1, 1));

    /** What {@code Shapes.block().clip(from, to, pos)} answers. */
    private static BlockHitResult clipCube(Vec3 from, Vec3 to, BlockPos pos) {
        Vec3 d = to.subtract(from);
        if (d.lengthSqr() < 1.0E-7) {
            return null;
        }
        Vec3 in = from.add(d.scale(0.001));
        double x = in.x - pos.getX(), y = in.y - pos.getY(), z = in.z - pos.getZ();
        if (x >= 0 && x < 1 && y >= 0 && y < 1 && z >= 0 && z < 1) {
            return new BlockHitResult(in, Direction.getNearest(d.x, d.y, d.z).getOpposite(), pos, true);
        }
        return AABB.clip(CUBE, from, to, pos);
    }
}
