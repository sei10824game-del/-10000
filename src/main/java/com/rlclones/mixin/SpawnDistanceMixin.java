package com.rlclones.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.NaturalSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** For each spot a mob may come up at, the nearest of all players: how far each is comes first, and whether it is a spectator only for the nearest so far. */
@Mixin(NaturalSpawner.class)
public abstract class SpawnDistanceMixin {
    @Redirect(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getNearestPlayer(DDDDZ)Lnet/minecraft/world/entity/player/Player;"))
    private static Player rlclones$nearest(ServerLevel level, double x, double y, double z, double range, boolean noCreative) {
        if (range >= 0 || noCreative) {
            return level.getNearestPlayer(x, y, z, range, noCreative);
        }
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (Player p : level.players()) {
            double d = p.distanceToSqr(x, y, z);
            if (d < best && !p.isSpectator()) {
                best = d;
                nearest = p;
            }
        }
        return nearest;
    }
}
