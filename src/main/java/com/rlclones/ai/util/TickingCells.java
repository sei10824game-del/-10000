package com.rlclones.ai.util;

/** Of a chunk section: could the block in this cell want a random tick (grass, crops, lava)? */
public interface TickingCells {
    /** Draws a section is asked for before it is looked through: ten seconds. Most chunks a clone walks past are gone by then, and looking through costs as much as that. */
    int LOOKED_THROUGH_AFTER = 600;

    /** Never false for one that could; true as long as the section has not been looked through. */
    boolean rlclones$mayTick(int x, int y, int z);
}
