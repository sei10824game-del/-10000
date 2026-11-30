package com.rlclones.clone;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import java.util.ArrayDeque;
import java.util.Set;

/** Experimental shadow proof: in audit mode every original update runs. */
public final class StableTrackingAudit {
    public static final boolean AUDIT = Boolean.getBoolean("rlclones.auditStableTracking");
    public static final boolean ENABLED = !AUDIT && Boolean.getBoolean("rlclones.enableStableTracking");
    private record Check(Set<ServerPlayerConnection> seen, ServerPlayerConnection viewer, boolean stable, boolean before) {}
    private static final ThreadLocal<ArrayDeque<Check>> STACK = ThreadLocal.withInitial(ArrayDeque::new);
    private static long checked, stableChecks, mismatch;
    public static void enter(Set<ServerPlayerConnection> seen, ServerPlayer player, boolean stable) {
        STACK.get().push(new Check(seen, player.connection, stable, seen.contains(player.connection)));
    }
    public static void exit() {
        var stack = STACK.get();
        if (stack.isEmpty()) throw new IllegalStateException("Unmatched tracking audit");
        var check = stack.pop();
        checked++;
        if (check.stable) {
            stableChecks++;
            if (check.seen.contains(check.viewer) != check.before) {
                mismatch++;
                throw new IllegalStateException("Stable tracking prediction changed membership");
            }
        }
    }
    public static void report() {
        com.rlclones.RLClones.LOGGER.info("STABLE-TRACKING checked={} stable={} mismatches={}", checked, stableChecks, mismatch);
    }
}
