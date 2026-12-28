package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import com.rlclones.clone.Loner;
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
public abstract class MobDespawnMixin implements Loner {
    @Unique
    private int rlclones$company;
    @Unique
    private long rlclones$aloneUntil;
    @Unique
    private boolean rlclones$unwatched;

    @Override
    public boolean rlclones$alone(long now) {
        return rlclones$unwatched && now < rlclones$aloneUntil;
    }

    @Redirect(method = "checkDespawn", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/Entity;D)Lnet/minecraft/world/entity/player/Player;"))
    private Player rlclones$anyoneNear(Level level, Entity self, double range) {
        double near = self.getType().getCategory().getNoDespawnDistance();
        near *= near;
        if (level.getEntity(rlclones$company) instanceof Player last && !last.isSpectator()
                && (level.getGameTime() < rlclones$aloneUntil || last.distanceToSqr(self) < near)) {
            return last; // (still near; or the nearest a moment ago)
        }
        rlclones$aloneUntil = 0;
        boolean watched = false;
        for (Player p : level.players()) {
            double d = p.distanceToSqr(self);
            if (d < near && !p.isSpectator()) {
                rlclones$company = p.getId();
                return p;
            }
            watched |= d < 128 * 128 && !(p instanceof ClonePlayer);
        }
        Player nearest = level.getNearestPlayer(self, range);
        if (nearest != null) {
            rlclones$company = nearest.getId();
            rlclones$aloneUntil = level.getGameTime() + 10;
            rlclones$unwatched = !watched;
        }
        return nearest;
    }
}
