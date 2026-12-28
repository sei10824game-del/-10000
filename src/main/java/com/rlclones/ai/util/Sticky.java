package com.rlclones.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocks that hold fast whoever walks into them. To the path finder a web is thin air: whole rows of them were waded through, three seconds a block.
 * Known from the start: the web; the like of it from other mods is known once one of us has been caught in it.
 * ponytail: what slows a body in some way of its own (an effect, a push back) is not noticed; add a look at the speed really made if such a mod turns up.
 */
public final class Sticky {
    private static final Set<Block> BLOCKS = ConcurrentHashMap.newKeySet();

    static {
        BLOCKS.add(Blocks.COBWEB);
    }

    private Sticky() {
    }

    public static boolean is(Block block) {
        return BLOCKS.contains(block);
    }

    /** One of us is in it, and it lets us move at this part of our speed. */
    public static void felt(Block block, Vec3 speed) {
        if (Math.min(speed.x, speed.z) < 0.7) {
            BLOCKS.add(block);
        }
    }

    /** A cell to stand in with one at our feet or our head. */
    public static boolean at(BlockGetter level, BlockPos.MutableBlockPos p, int x, int y, int z) {
        return is(level.getBlockState(p.set(x, y, z)).getBlock()) || is(level.getBlockState(p.set(x, y + 1, z)).getBlock());
    }
}
