package com.rlclones.clone;

/** A mob that knows whether anybody is about (MobDespawnMixin). */
public interface Loner {
    /** No player and no clone within the distance (32 blocks) where mobs keep moving, and no human who could see it. */
    boolean rlclones$alone(long now);
}
