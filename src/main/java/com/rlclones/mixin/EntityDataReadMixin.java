package com.rlclones.mixin;

import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.locks.Lock;

/**
 * Reading one value of an entity (health, pose, flags) takes no lock. The lock only guards the shape of the item map, which is complete once the
 * entity is constructed, and values are written by {@code set} without it anyway. With 200 clones asking isAlive() of each other this was 9% of the
 * server thread. {@code require = 0}: another optimisation mod that already rewrote getItem simply wins.
 */
@Mixin(SynchedEntityData.class)
public abstract class EntityDataReadMixin {
    @Redirect(method = "getItem", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/locks/Lock;lock()V", remap = false), require = 0)
    private void rlclones$readWithoutLock(Lock lock) {
    }

    @Redirect(method = "getItem", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/locks/Lock;unlock()V", remap = false), require = 0)
    private void rlclones$nothingToUnlock(Lock lock) {
    }
}
