package com.rlclones.clone;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.server.network.ServerPlayerConnection;
import java.util.ArrayDeque;
import java.util.Set;

/** Shadow all eligible pairs and transitions, without skipping original tracking. */
@Mod.EventBusSubscriber(modid = "rlclones", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StableTrackingAudit {
    public static final boolean AUDIT = Boolean.getBoolean("rlclones.auditStableTracking");
    public static final boolean ENABLED = !AUDIT && Boolean.getBoolean("rlclones.enableStableTracking");
    private static final class Check {
        final Set<ServerPlayerConnection> seen;
        final ServerPlayerConnection viewer;
        final Entity target;
        final int expected;
        final boolean before;
        int starts, stops;
        Check(Set<ServerPlayerConnection> seen, ServerPlayerConnection viewer, Entity target, int expected) {
            this.seen=seen; this.viewer=viewer; this.target=target; this.expected=expected;
            before=seen.contains(viewer);
        }
    }
    private static final ThreadLocal<ArrayDeque<Check>> STACK = ThreadLocal.withInitial(ArrayDeque::new);
    private static long checked, eligible, transitions, mismatch;
    public static void enter(Set<ServerPlayerConnection> seen, ServerPlayer player, Entity target, int expected) {
        STACK.get().push(new Check(seen, player.connection, target, expected));
    }
    public static void exit() {
        var stack = STACK.get();
        if (stack.isEmpty()) { mismatch++; return; }
        var check = stack.pop();
        checked++;
        if (check.expected < 0) return;
        eligible++;
        boolean expected=check.expected==1;
        boolean transition=expected!=check.before;
        if (transition) transitions++;
        if (check.seen.contains(check.viewer)!=expected
                || check.starts!=(transition && expected ? 1 : 0)
                || check.stops!=(transition && !expected ? 1 : 0)) {
            mismatch++;
            if (mismatch<=5) com.rlclones.RLClones.LOGGER.warn(
                    "DIRECT-TRACKING mismatch target={} expected={} before={} starts={} stops={}",
                    check.target.getId(),expected,check.before,check.starts,check.stops);
        }
    }
    private static void trackingEvent(PlayerEvent event, Entity target, boolean start) {
        if (!AUDIT || !(event.getEntity() instanceof ServerPlayer player)) return;
        for (Check check : STACK.get()) {
            if (check.target==target && check.viewer==player.connection) {
                if (start) check.starts++; else check.stops++;
                break;
            }
        }
    }
    @SubscribeEvent public static void start(PlayerEvent.StartTracking event) { trackingEvent(event,event.getTarget(),true); }
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking event) { trackingEvent(event,event.getTarget(),false); }

    public static void report() {
        com.rlclones.RLClones.LOGGER.info("DIRECT-TRACKING checked={} eligible={} transitions={} mismatches={}",checked,eligible,transitions,mismatch);
    }
}
