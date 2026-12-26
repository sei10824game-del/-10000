package com.rlclones.mixin;

import com.rlclones.Config;
import com.rlclones.clone.ChunkReach;
import com.rlclones.clone.ClonePlayer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TickingTracker;
import net.minecraft.server.level.TicketType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * A player keeps every chunk its client may draw loaded and alive: some 600 of them. A dozen clones spread over the country held ten thousand, and those were
 * nine tenths of the tick. A clone draws nothing. It keeps what it can see (128 blocks) loaded and the nearer part of it alive.
 * What a human keeps loaded stays as it was. (Without this mixin a clone holds chunks like any player.)
 */
@Mixin(DistanceManager.class)
public abstract class CloneTicketMixin implements ChunkReach {
    @Unique
    private static final TicketType<Integer> RLCLONES$CLONE = TicketType.create("rlclones_clone", Integer::compare);
    @Unique
    private static final int RLCLONES$ENTITY_TICKING = 31;

    @Shadow @Final Long2ObjectMap<ObjectSet<ServerPlayer>> playersPerChunk;
    @Shadow @Final private TickingTracker tickingTicketsTracker;
    @Shadow private int simulationDistance;
    @Unique private int rlclones$view;
    @Unique private List<ServerPlayer> rlclones$staying = List.of();

    @Shadow public abstract void addPlayer(SectionPos pos, ServerPlayer player);

    @Inject(method = "updatePlayerTickets", at = @At("HEAD"))
    private void rlclones$view(int view, CallbackInfo ci) {
        rlclones$view = view;
    }

    @Override
    public int rlclones$loadLevel(int alive) {
        return Math.max(0, rlclones$view - alive); // (loaded are two more than that: the game puts them around what is alive)
    }

    @Inject(method = "addPlayer", at = @At("HEAD"))
    private void rlclones$comes(SectionPos pos, ServerPlayer player, CallbackInfo ci) {
        if (player instanceof ClonePlayer clone) {
            rlclones$release(pos, clone);
            clone.chunkTicket = Math.min(Config.get(Config.CLONE_SIMULATION, 6), simulationDistance);
        }
    }

    /** Monsters spawn, and are counted, where the clone keeps the world alive: as many to a chunk as ever ({@link CloneChunkLevelMixin} says the same when asked again). */
    @ModifyArg(method = "addPlayer", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/DistanceManager$FixedPlayerDistanceChunkTracker;update(JIZ)V"))
    private int rlclones$spawns(long chunk, int level, boolean closer) {
        int alive = rlclones$clonesOnly(playersPerChunk.get(chunk));
        return alive < 0 ? level : Math.max(0, 8 - alive);
    }

    @ModifyArg(method = "addPlayer", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/DistanceManager$PlayerTicketTracker;update(JIZ)V"))
    private int rlclones$loads(long chunk, int level, boolean closer) {
        int alive = rlclones$clonesOnly(playersPerChunk.get(chunk));
        return alive < 0 ? level : rlclones$loadLevel(alive);
    }

    @Inject(method = "addPlayer", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/TickingTracker;addTicket(Lnet/minecraft/server/level/TicketType;Lnet/minecraft/world/level/ChunkPos;ILjava/lang/Object;)V"))
    private void rlclones$alive(SectionPos pos, ServerPlayer player, CallbackInfo ci) {
        if (player instanceof ClonePlayer clone) {
            tickingTicketsTracker.addTicket(RLCLONES$CLONE, pos.chunk(), RLCLONES$ENTITY_TICKING - clone.chunkTicket, clone.getId());
            ci.cancel();
        }
    }

    @Inject(method = "removePlayer", at = @At("HEAD"))
    private void rlclones$leaves(SectionPos pos, ServerPlayer player, CallbackInfo ci) {
        if (player instanceof ClonePlayer clone) {
            rlclones$release(pos, clone);
            return;
        }
        // the last human goes, clones stay: the game only lets a chunk's surroundings go when nobody at all is left in it
        ObjectSet<ServerPlayer> here = playersPerChunk.get(pos.chunk().toLong());
        if (here != null && here.size() > 1 && here.contains(player)) {
            List<ServerPlayer> clones = here.stream().filter(p -> p instanceof ClonePlayer).toList();
            if (clones.size() == here.size() - 1) {
                clones.forEach(here::remove);
                rlclones$staying = clones;
            }
        }
    }

    @Inject(method = "removePlayer", at = @At("RETURN"))
    private void rlclones$left(SectionPos pos, ServerPlayer player, CallbackInfo ci) {
        List<ServerPlayer> back = rlclones$staying;
        rlclones$staying = List.of();
        back.forEach(p -> addPlayer(pos, p));
    }

    @Unique
    private void rlclones$release(SectionPos pos, ClonePlayer clone) {
        if (clone.chunkTicket >= 0) {
            tickingTicketsTracker.removeTicket(RLCLONES$CLONE, pos.chunk(), RLCLONES$ENTITY_TICKING - clone.chunkTicket, clone.getId());
            clone.chunkTicket = -1;
        }
    }

    /** How far the clones in a chunk reach, -1 = a human is among them. */
    @Unique
    private static int rlclones$clonesOnly(ObjectSet<ServerPlayer> here) {
        int alive = 0;
        for (ServerPlayer p : here) {
            if (!(p instanceof ClonePlayer c)) {
                return -1;
            }
            alive = Math.max(alive, c.chunkTicket);
        }
        return alive;
    }
}
