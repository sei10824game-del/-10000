package com.rlclones.clone;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.server.network.ServerPlayerConnection;
import java.util.ArrayDeque;
import java.util.Set;

/** Experimental shadow proof: in audit mode every original update runs. */
@Mod.EventBusSubscriber(modid = "rlclones", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StableTrackingAudit {
    public static final boolean AUDIT = Boolean.getBoolean("rlclones.auditStableTracking");
    // Rejected by the 400-clone shadow audit (187,672 mismatch observations).
    // Retain the probe for research, but never cancel vanilla tracking in this revision.
    public static final boolean ENABLED = false;
    private record Check(Set<ServerPlayerConnection> seen, ServerPlayerConnection viewer, Entity target, boolean stable, boolean before) {}
    private static final ThreadLocal<ArrayDeque<Check>> STACK = ThreadLocal.withInitial(ArrayDeque::new);
    private static long checked, stableChecks, mismatch;
    public static void enter(Set<ServerPlayerConnection> seen, ServerPlayer player, Entity target, boolean stable) {
        STACK.get().push(new Check(seen, player.connection, target, stable, seen.contains(player.connection)));
    }
    public static void exit() {
        var stack = STACK.get();
        if (stack.isEmpty()) { mismatch++; return; }
        var check = stack.pop();
        checked++;
        if (check.stable) {
            stableChecks++;
            if (check.seen.contains(check.viewer) != check.before) {
                mismatch++;
                if (mismatch <= 5) com.rlclones.RLClones.LOGGER.warn("STABLE-TRACKING membership mismatch target={} viewer={}", check.target.getId(), System.identityHashCode(check.viewer));
            }
        }
    }
    private static void trackingEvent(PlayerEvent event, Entity target) {
        if (!AUDIT || !(event.getEntity() instanceof ServerPlayer player)) return;
        for (Check check : STACK.get()) {
            if (check.stable && check.target == target && check.viewer == player.connection) {
                mismatch++;
                if (mismatch <= 5) com.rlclones.RLClones.LOGGER.warn("STABLE-TRACKING unexpected event {} target={} viewer={}", event.getClass().getSimpleName(), target.getId(), player.getId());
            }
        }
    }
    @SubscribeEvent public static void start(PlayerEvent.StartTracking event) { trackingEvent(event, event.getTarget()); }
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking event) { trackingEvent(event, event.getTarget()); }

    public static void report() {
        com.rlclones.RLClones.LOGGER.info("STABLE-TRACKING checked={} stable={} mismatches={}", checked, stableChecks, mismatch);
    }
}
