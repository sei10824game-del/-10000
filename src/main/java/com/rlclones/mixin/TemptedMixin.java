package com.rlclones.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Every animal asks all players of the world every other tick what they hold, to follow one within ten blocks. In a crowd: only those who stand that near. */
@Mixin(TemptGoal.class)
public abstract class TemptedMixin {
    @Redirect(method = "canUse", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/player/Player;"))
    private Player rlclones$whoIsNear(Level level, TargetingConditions conditions, LivingEntity mob) {
        return level.players().size() < 24 ? level.getNearestPlayer(conditions, mob)
                : level.getNearestEntity(level.getEntitiesOfClass(Player.class, mob.getBoundingBox().inflate(11)), conditions, mob, mob.getX(), mob.getY(), mob.getZ());
    }
}
