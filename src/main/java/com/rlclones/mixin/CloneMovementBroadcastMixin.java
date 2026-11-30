package com.rlclones.mixin;

import com.rlclones.clone.CloneConnection;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Experimental only: do not forward known vanilla movement packets to the exact
 * synthetic connection which would discard them. Keep tracking membership, pairing,
 * chunk tickets, event hooks, sound, custom packets, and real clients unchanged.
 * Other mods may hook listener sends, so this is not a proven compatibility fix.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class CloneMovementBroadcastMixin {
    @Unique private static final boolean rlclones$disabled =
        Boolean.getBoolean("rlclones.disableExperimentalMovementBroadcast");

    @Redirect(method = "broadcast", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerPlayerConnection;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void rlclones$skipDiscardedMovement(ServerPlayerConnection receiver, Packet<?> packet) {
        if (!rlclones$disabled && receiver.getClass() == ServerGamePacketListenerImpl.class
            && rlclones$isVanillaMovement(packet)) {
            ServerGamePacketListenerImpl listener = (ServerGamePacketListenerImpl) receiver;
            if (listener.getPlayer() != null && listener.getPlayer().getClass() == ClonePlayer.class
                && listener.connection != null && listener.connection.getClass() == CloneConnection.class) {
                return;
            }
        }
        receiver.send(packet);
    }

    @Unique
    private static boolean rlclones$isVanillaMovement(Packet<?> packet) {
        if (packet == null) return false;
        Class<?> type = packet.getClass();
        return type == ClientboundMoveEntityPacket.Pos.class
            || type == ClientboundMoveEntityPacket.Rot.class
            || type == ClientboundMoveEntityPacket.PosRot.class
            || type == ClientboundRotateHeadPacket.class
            || type == ClientboundTeleportEntityPacket.class;
    }
}
