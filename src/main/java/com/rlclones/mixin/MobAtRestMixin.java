package com.rlclones.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A beast that stands about is pressed against the ground by its weight each tick, and all blocks round it are looked at for that: the beasts and monsters round a crowd
 * cost as much as its own steps. One that lies still on the same block as the tick before goes through it every eighth tick only (as clones do, see ClonePlayer.travel).
 * Any push, hop, water, a change of the block below: at once. In small company all is as ever.
 */
@Mixin(LivingEntity.class)
public abstract class MobAtRestMixin extends Entity {
    @Shadow
    protected boolean jumping;
    @Unique
    private Vec3 rlclones$restsAt;
    @Unique
    private BlockState rlclones$restsOn;

    private MobAtRestMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$rests(Vec3 input, CallbackInfo ci) {
        if (level().isClientSide || !((Object) this instanceof Mob)) {
            return;
        }
        Vec3 v = getDeltaMovement();
        BlockPos below = mainSupportingBlockPos.orElse(null);
        if (below == null || input.x != 0 || input.y != 0 || input.z != 0 || v.x != 0 || v.z != 0 || v.y > 0 || v.y < -0.1 || jumping || !onGround() || fallDistance != 0
                || isPassenger() || isNoGravity() || noPhysics || level().players().size() < 24) {
            rlclones$restsAt = null;
            return;
        }
        BlockState under = level().getBlockState(below);
        if (under == rlclones$restsOn && position().equals(rlclones$restsAt) && (tickCount + getId()) % 8 != 0 && level().getBlockState(blockPosition()).isAir()) {
            ci.cancel();
            return;
        }
        rlclones$restsAt = position();
        rlclones$restsOn = under;
    }
}
