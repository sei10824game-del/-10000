package com.rlclones.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Whoever takes a step asks what stands in the way, and for that the game goes through every section of the world with something in it that lies on the same 16 blocks of x,
 * from one end to the other: the further a crowd spreads the longer each step takes. For a small box its few sections are looked up one by one, in the same order.
 */
@Mixin(EntitySectionStorage.class)
public abstract class EntityLookupMixin<T extends EntityAccess> {
    @Shadow
    @Final
    private Long2ObjectMap<EntitySection<T>> sections;

    @Inject(method = "forEachAccessibleNonEmptySection", at = @At("HEAD"), cancellable = true, require = 0)
    private void rlclones$oneByOne(AABB box, AbortableIterationConsumer<EntitySection<T>> consumer, CallbackInfo ci) {
        int minY = SectionPos.posToSectionCoord(box.minY - 4);
        int maxY = SectionPos.posToSectionCoord(box.maxY);
        int minZ = SectionPos.posToSectionCoord(box.minZ - 2);
        int maxZ = SectionPos.posToSectionCoord(box.maxZ + 2);
        if (((long) maxY - minY + 1) * ((long) maxZ - minZ + 1) > 16 + sections.size() / 128) {
            return; // (a big box: the long way is the shorter one)
        }
        ci.cancel();
        int maxX = SectionPos.posToSectionCoord(box.maxX + 2);
        for (int x = SectionPos.posToSectionCoord(box.minX - 2); x <= maxX; x++) {
            // (the game's order: what is below zero comes after the rest)
            if (rlclones$column(x, Math.max(minZ, 0), maxZ, minY, maxY, consumer) || rlclones$column(x, minZ, Math.min(maxZ, -1), minY, maxY, consumer)) {
                return;
            }
        }
    }

    @Unique
    private boolean rlclones$column(int x, int fromZ, int toZ, int minY, int maxY, AbortableIterationConsumer<EntitySection<T>> consumer) {
        for (int z = fromZ; z <= toZ; z++) {
            if (rlclones$sections(x, z, Math.max(minY, 0), maxY, consumer) || rlclones$sections(x, z, minY, Math.min(maxY, -1), consumer)) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private boolean rlclones$sections(int x, int z, int fromY, int toY, AbortableIterationConsumer<EntitySection<T>> consumer) {
        for (int y = fromY; y <= toY; y++) {
            EntitySection<T> section = sections.get(SectionPos.asLong(x, y, z));
            if (section != null && !section.isEmpty() && section.getStatus().isAccessible() && consumer.accept(section).shouldAbort()) {
                return true;
            }
        }
        return false;
    }
}
