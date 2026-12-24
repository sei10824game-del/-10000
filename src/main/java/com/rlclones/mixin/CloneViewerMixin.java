package com.rlclones.mixin;

import com.google.common.collect.Iterators;
import com.rlclones.clone.ClonePlayer;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.Set;

/**
 * Entity tracking and chunk watching exist to tell a client what to draw. A clone has no client ({@link com.rlclones.clone.CloneConnection}
 * drops every such packet), yet vanilla tested every entity against every clone each tick and serialised whole chunks for it. So a clone is
 * never a viewer. What stays as it was: humans see clones, clones hold their chunk tickets (loading, ticking, mob spawning), and sounds,
 * which are sent by distance and not through the tracker.
 */
@Mixin(ChunkMap.class)
public abstract class CloneViewerMixin {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Int2ObjectMap<?> entityMap;

    @Shadow private boolean skipPlayer(ServerPlayer player) { throw new AssertionError(); }
    @Shadow @Final private net.minecraft.server.level.PlayerMap playerMap;

    /** Within the same chunk section nothing but "which humans see this clone" can change; crossing into another one takes vanilla's way. */
    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void rlclones$moveClone(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof ClonePlayer && player.getLastSectionPos().asLong() == SectionPos.asLong(player.blockPosition())
                && playerMap.ignored(player) == skipPlayer(player)) {
            if (entityMap.get(player.getId()) instanceof TrackedEntityInvoker tracked) {
                tracked.rlclones$updatePlayers(level.players());
            }
            ci.cancel();
        }
    }

    @Inject(method = "updateChunkTracking", at = @At("HEAD"), cancellable = true)
    private void rlclones$noChunksForClones(ServerPlayer player, ChunkPos pos, MutableObject<ClientboundLevelChunkWithLightPacket> packet,
                                            boolean was, boolean is, CallbackInfo ci) {
        if (player instanceof ClonePlayer) {
            ci.cancel();
        }
    }

    /** The receivers of block, light and chunk packets. */
    @Redirect(method = "getPlayers", at = @At(value = "INVOKE", target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<ServerPlayer> rlclones$humansOnly(Set<ServerPlayer> watching) {
        return Iterators.filter(watching.iterator(), p -> !(p instanceof ClonePlayer));
    }
}
