package com.rlclones.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An item lying on the ground is moved by the game on one tick in four, but on the other three all blocks round it are looked at as well: with what a crowd leaves
 * lying about that was 5 % of the tick. On those three it only grows older. (Water or a block that comes over it is noticed up to three ticks later.) In small company
 * all is as ever, as with {@link MobAtRestMixin}.
 */
@Mixin(ItemEntity.class)
public abstract class ItemAtRestMixin extends Entity {
    @Shadow
    private int age;
    @Shadow
    private int pickupDelay;
    @Shadow(remap = false)
    public int lifespan;

    private ItemAtRestMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Inject(method = "tick", cancellable = true, require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void rlclones$lies(CallbackInfo ci) {
        if (level().isClientSide || !onGround() || (tickCount + getId()) % 4 == 0 || tickCount % 40 == 0 || getDeltaMovement().horizontalDistanceSqr() > 1.0E-5
                || noPhysics || isInsidePortal || isOnPortalCooldown() || isInFluidType() || isOnFire() || isPassenger() || age + 1 >= lifespan
                || level().players().size() < 24) {
            return;
        }
        if (pickupDelay > 0 && pickupDelay != 32767) {
            pickupDelay--;
        }
        if (age != -32768) {
            age++;
        }
        ci.cancel();
    }
}
