package com.rlclones.clone;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import javax.annotation.Nullable;

/** Who is near a chunk (ChunkCompanyMixin). */
public interface ChunkCompany {
    /** Some player near enough for mobs to come up in that chunk: the one that was near it last time, as a rule. */
    @Nullable
    ServerPlayer rlclones$near(ChunkPos pos);

    /** The game's own rule: 128 blocks from its middle, and no spectator. */
    static boolean near(ServerPlayer p, ChunkPos pos) {
        double dx = pos.getMiddleBlockX() - p.getX();
        double dz = pos.getMiddleBlockZ() - p.getZ();
        return dx * dx + dz * dz < 128 * 128 && !p.isSpectator();
    }
}
