package com.rlclones.mixin;

import com.rlclones.ai.util.TickingCells;
import com.rlclones.ai.util.TickingSections;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A block drawn for a random tick is only fetched if it is one that ticks ({@link TickingCellsMixin}). */
@Mixin(ServerLevel.class)
public abstract class RandomTickMixin {
    @Redirect(method = "tickChunk", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private LevelChunkSection[] rlclones$ticking(LevelChunk chunk) {
        return ((TickingSections) chunk).rlclones$tickingSections(((ServerLevel) (Object) this).getGameTime());
    }

    @Redirect(method = "tickChunk", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState rlclones$drawn(LevelChunkSection section, int x, int y, int z) {
        return ((TickingCells) section).rlclones$mayTick(x, y, z) ? section.getBlockState(x, y, z) : Blocks.AIR.defaultBlockState();
    }
}
