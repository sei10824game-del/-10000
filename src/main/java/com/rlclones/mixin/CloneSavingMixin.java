package com.rlclones.mixin;

import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The automatic save writes the humans at once and the clones a few a tick after it (see CloneManager.saveLater). */
@Mixin(PlayerList.class)
public abstract class CloneSavingMixin {
    @Shadow
    protected abstract void save(ServerPlayer player);

    @Redirect(method = "saveAll", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;save(Lnet/minecraft/server/level/ServerPlayer;)V"))
    private void rlclones$clonesLater(PlayerList list, ServerPlayer player) {
        CloneManager manager = CloneManager.peek();
        if (manager == null || !(player instanceof ClonePlayer clone) || !manager.saveLater(clone)) {
            this.save(player);
        }
    }
}
