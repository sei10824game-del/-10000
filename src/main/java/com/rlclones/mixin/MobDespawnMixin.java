package com.rlclones.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Each tick every mob looks for the nearest of all players, only to learn whether one is within the distance (32 blocks) where it stays and keeps moving:
 * any player that near gives the same answer. The one it was last time is tried first; with nobody near it is not asked again for half a second.
 */
@Mixin(Mob.class)
public abstract class MobDespawnMixin {
    @Unique
    private int rlclones$company;
    @Unique
    private int rlclones$aloneUntil;

    @Redirect(method = "checkDespawn", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/Entity;D)Lnet/minecraft/world/entity/player/Player;"))
    private Player rlclones$anyoneNear(Level level, Entity self, double range) {
        double near = self.getType().getCategory().getNoDespawnDistance();
        near *= near;
        if (level.getEntity(rlclones$company) instanceof Player last && last.distanceToSqr(self) < near && !last.isSpectator()) {
            return last;
        }
        if (self.tickCount < rlclones$aloneUntil && level.getEntity(rlclones$company) instanceof Player last) {
            return last; // (the nearest a moment ago)
        }
        for (Player p : level.players()) {
            if (p.distanceToSqr(self) < near && !p.isSpectator()) {
                rlclones$company = p.getId();
                return p;
            }
        }
        Player nearest = level.getNearestPlayer(self, range);
        if (nearest != null) {
            rlclones$company = nearest.getId();
            rlclones$aloneUntil = self.tickCount + 10;
        }
        return nearest;
    }
}
