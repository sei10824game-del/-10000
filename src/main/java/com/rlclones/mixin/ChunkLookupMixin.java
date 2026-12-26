package com.rlclones.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The server remembers the last four chunks asked for; any other lookup takes out a load ticket first, even for a chunk that is loaded.
 * Clones all over the place miss those four all the time: a loaded chunk is handed out without a ticket.
 * (require = 0: a mod that replaces this method brings a quick lookup of its own.)
 */
@Mixin(ServerChunkCache.class)
public abstract class ChunkLookupMixin {
    @Shadow
    public abstract LevelChunk getChunkNow(int x, int z);

    @Inject(method = "getChunk", require = 0, cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;getChunkFutureMainThread(IILnet/minecraft/world/level/chunk/ChunkStatus;Z)Ljava/util/concurrent/CompletableFuture;"))
    private void rlclones$loaded(int x, int z, ChunkStatus status, boolean load, CallbackInfoReturnable<ChunkAccess> cir) {
        LevelChunk chunk = status == ChunkStatus.FULL ? this.getChunkNow(x, z) : null;
        if (chunk != null) {
            cir.setReturnValue(chunk);
        }
    }
}
