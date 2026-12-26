package com.rlclones.mixin;

import com.rlclones.clone.ClonePlayer;
import java.util.Set;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Statistics changed since they were last sent to the client: a clone has none to send them to (the values themselves are counted and saved as ever). */
@Mixin(ServerStatsCounter.class)
public abstract class CloneStatisticsMixin {
    @Redirect(method = "setValue", require = 0, at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"))
    private boolean rlclones$nobodyToTell(Set<Object> dirty, Object stat, Player player, Stat<?> same, int value) {
        return !(player instanceof ClonePlayer) && dirty.add(stat);
    }
}
