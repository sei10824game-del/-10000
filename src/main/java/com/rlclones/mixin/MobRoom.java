package com.rlclones.mixin;

import net.minecraft.world.entity.MobCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What is counted for one player: is there room for another mob of a kind? */
@Mixin(targets = "net.minecraft.world.level.LocalMobCapCalculator$MobCounts")
public interface MobRoom {
    @Invoker("canSpawn")
    boolean rlclones$room(MobCategory category);
}
