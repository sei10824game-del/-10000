package com.rlclones.mixin;

import com.rlclones.ai.util.TickingSections;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Looked over anew every 16 ticks: the first crop in a section where nothing grew has to wait that long, at most, before it can be drawn. */
@Mixin(LevelChunk.class)
public abstract class TickingSectionsMixin implements TickingSections {
    @Unique
    private static final LevelChunkSection rlclones$NOTHING = new LevelChunkSection(
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES), null);

    @Unique
    private LevelChunkSection[] rlclones$ticking;

    @Override
    public LevelChunkSection[] rlclones$tickingSections(long now) {
        LevelChunkSection[] ticking = rlclones$ticking;
        if (ticking == null || (now + hashCode() & 15) == 0) {
            LevelChunkSection[] all = ((LevelChunk) (Object) this).getSections();
            if (ticking == null) {
                rlclones$ticking = ticking = new LevelChunkSection[all.length];
            }
            for (int i = 0; i < all.length; i++) {
                ticking[i] = all[i].isRandomlyTicking() ? all[i] : rlclones$NOTHING;
            }
        }
        return ticking;
    }
}
