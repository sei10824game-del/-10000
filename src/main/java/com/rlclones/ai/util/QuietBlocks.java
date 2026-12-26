package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Vanilla blocks a path may pass right beside without a thought: no fire, no water, no thorns. Other mods' blocks are never in here (they may decide by position). */
public final class QuietBlocks {
    private static final Set<BlockState> QUIET = ConcurrentHashMap.newKeySet();
    private static final Set<BlockState> OTHER = ConcurrentHashMap.newKeySet();

    private QuietBlocks() {
    }

    public static boolean quiet(BlockState state) {
        if (state.is(Blocks.AIR) || QUIET.contains(state)) {
            return true;
        }
        if (OTHER.contains(state)) {
            return false;
        }
        var key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        boolean quiet = key != null && key.getNamespace().equals("minecraft") && state.getFluidState().isEmpty() && !WalkNodeEvaluator.isBurningBlock(state)
                && state.getAdjacentBlockPathType(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null, BlockPathTypes.WALKABLE) == null;
        (quiet ? QUIET : OTHER).add(state);
        return quiet;
    }

    /** Tags may have changed. */
    public static void clear() {
        QUIET.clear();
        OTHER.clear();
    }
}
