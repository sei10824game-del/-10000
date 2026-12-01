package com.rlclones.mixin;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkMap.class)
public interface ChunkMapDistanceAccessor {
    @Accessor("viewDistance") int rlclones$viewDistance();
}
