package com.rlclones.clone;

/** What the chunk trackers of a level ask about clones (DistanceManager implements it by mixin). */
public interface ChunkReach {
    /** The level a clone's own chunk has where chunks up to the view distance are loaded around level 0: the higher, the less is loaded. */
    int rlclones$loadLevel(int alive);
}
