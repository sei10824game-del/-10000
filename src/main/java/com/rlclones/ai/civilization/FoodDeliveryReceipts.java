package com.rlclones.ai.civilization;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A delivery receipt outlives the AI task. Confined to the server thread. */
final class FoodDeliveryReceipts {
    static final long TTL = 12000;
    static final class Delivery {
        final UUID recipient;
        final String name;
        final long issued;
        boolean credited;
        Delivery(UUID recipient, String name, long issued) {
            this.recipient = recipient; this.name = name; this.issued = issued;
        }
    }
    private record Gift(Delivery delivery, int remaining) {}
    record Receipt(Delivery delivery, int accepted, boolean first) {}
    private final Map<UUID, Gift> gifts = new HashMap<>();
    private static boolean expired(Delivery d, long now) {
        return now < d.issued || now - d.issued > TTL;
    }
    void expire(long now) {
        if (!gifts.isEmpty()) gifts.values().removeIf(g -> expired(g.delivery, now));
    }
    void register(UUID id, Delivery d, int amount) {
        if (amount <= 0) throw new IllegalArgumentException("empty gift");
        if (gifts.putIfAbsent(id, new Gift(d, amount)) != null)
            throw new IllegalArgumentException("duplicate gift");
    }
    Receipt accept(UUID recipient, UUID id, int count, long now) {
        Gift g = gifts.get(id);
        if (g == null) return null;
        Delivery d = g.delivery;
        if (expired(d, now)) { gifts.remove(id); return null; }
        if (!d.recipient.equals(recipient) || count <= 0) return null;
        int accepted = Math.min(count, g.remaining);
        if (accepted == g.remaining) gifts.remove(id);
        else gifts.put(id, new Gift(d, g.remaining - accepted));
        boolean first = !d.credited;
        d.credited = true;
        return new Receipt(d, accepted, first);
    }
}
