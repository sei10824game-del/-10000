package com.rlclones.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Arrays;
import java.util.concurrent.locks.Lock;

/**
 * Reading one value of an entity (health, pose, flags) takes no lock. The lock only guards the shape of the item map, which is complete once the
 * entity is constructed, and values are written by {@code set} without it anyway. With 200 clones asking isAlive() of each other this was 9% of the
 * server thread. {@code require = 0}: another optimisation mod that already rewrote getItem simply wins.
 */
@Mixin(SynchedEntityData.class)
public abstract class EntityDataReadMixin {
    /** The items once more, by id: health and the like are read thousands of times a tick, each time through a hash map. */
    @Unique
    private SynchedEntityData.DataItem<?>[] rlclones$byId = new SynchedEntityData.DataItem<?>[24];

    @Redirect(method = "createDataItem", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;put(ILjava/lang/Object;)Ljava/lang/Object;", remap = false), require = 0)
    private Object rlclones$keep(Int2ObjectMap<Object> map, int id, Object item) {
        if (id >= rlclones$byId.length) {
            rlclones$byId = Arrays.copyOf(rlclones$byId, Math.max(id + 1, rlclones$byId.length * 2));
        }
        rlclones$byId[id] = (SynchedEntityData.DataItem<?>) item;
        return map.put(id, item);
    }

    @Redirect(method = "getItem", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;get(I)Ljava/lang/Object;", remap = false), require = 0)
    private Object rlclones$read(Int2ObjectMap<Object> map, int id) {
        SynchedEntityData.DataItem<?>[] items = rlclones$byId;
        Object item = id < items.length ? items[id] : null;
        return item != null ? item : map.get(id);
    }

    @Redirect(method = "getItem", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/locks/Lock;lock()V", remap = false), require = 0)
    private void rlclones$readWithoutLock(Lock lock) {
    }

    @Redirect(method = "getItem", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/locks/Lock;unlock()V", remap = false), require = 0)
    private void rlclones$nothingToUnlock(Lock lock) {
    }
}
