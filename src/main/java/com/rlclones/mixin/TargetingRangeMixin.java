package com.rlclones.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every animal looks at what every player holds, however far off, and only then at the distance: with hundreds of clones about that is what animals cost.
 * Whoever is over twice the range away is out at once (visibility can shorten the range; no mod is known to double it).
 */
@Mixin(TargetingConditions.class)
public abstract class TargetingRangeMixin {
    @Shadow
    private double range;

    @Inject(method = "test", at = @At("HEAD"), cancellable = true)
    private void rlclones$farOff(LivingEntity attacker, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        if (attacker != null && range > 0 && attacker.distanceToSqr(target) > 4 * Math.max(range * range, 4)) {
            cir.setReturnValue(false);
        }
    }
}
