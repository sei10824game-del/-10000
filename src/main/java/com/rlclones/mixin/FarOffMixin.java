package com.rlclones.mixin;

import com.rlclones.clone.CloneManager;
import com.rlclones.clone.Loner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Only while the server cannot keep up with a crowd: a mob that stands about with nobody within 32 blocks and no human in sight of it lives on one tick in four.
 * (What is after somebody, falls, burns, is hurt, ridden or on a lead goes on as ever.)
 */
@Mixin(ServerLevel.class)
public abstract class FarOffMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$slowly(Entity entity, CallbackInfo ci) {
        if (CloneManager.pace() < 3 || !(entity instanceof Mob mob)) {
            return;
        }
        long now = mob.level().getGameTime();
        if ((now + mob.getId()) % 4 != 0 && ((Loner) mob).rlclones$alone(now) && mob.getTarget() == null && (mob.onGround() || mob.isInWater())
                && mob.hurtTime == 0 && !mob.isOnFire() && !mob.isVehicle() && !mob.isLeashed()) {
            mob.setNoActionTime(mob.getNoActionTime() + 1); // (its time to vanish runs on)
            ci.cancel();
        }
    }
}
