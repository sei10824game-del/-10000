package com.rlclones.ai.util;

import net.minecraft.world.level.chunk.LevelChunkSection;

/** The sections of a chunk, for random ticks: those where nothing ticks are all one empty section, so that going through them does not fetch each from memory. */
public interface TickingSections {
    LevelChunkSection[] rlclones$tickingSections(long now);
}
