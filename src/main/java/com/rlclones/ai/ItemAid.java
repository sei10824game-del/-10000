package com.rlclones.ai;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Things between friends. A clone that lacks the item it needs for what it is about to do (a pickaxe for the mining,
 * a hoe for the field, torches for a dark plot...) asks in chat; a clone that has more of it than it needs says it is
 * bringing it, walks over and tosses it. Runs inside the FEED option (bringing a friend what it is short of).
 */
public final class ItemAid {
    public enum Status {WORKING, DONE, FAILED}

    public record Ask(UUID from, String name, String item, int count, long tick) {
    }

    private static final List<TagKey<Item>> SAME_USE = List.of(ItemTags.LOGS, ItemTags.PLANKS, ItemTags.COALS, ItemTags.STONE_CRAFTING_MATERIALS);

    /** The items asked for by name: every open request is held against every slot of every bag. */
    private static final Map<String, Item> ASKED = new HashMap<>();

    private final ClonePlayer self;
    private final Motor motor;
    private final List<Ask> asks = new ArrayList<>();
    /** Item asked for -> when (one ask a minute per item). */
    private final Map<String, Long> lastAsked = new HashMap<>();
    /** Item asked for -> when a friend said it is bringing it. */
    private final Map<String, Long> coming = new HashMap<>();
    /** R-27: asks that come from a digger's "DIGGING tier" line and our better pickaxe: the only one we have may go. */
    private final java.util.Set<Ask> offered = new java.util.HashSet<>();
    /** When we last offered a digger our pickaxe. */
    private final java.util.Map<UUID, Long> lentTo = new java.util.HashMap<>();
    @Nullable
    private Ask helping;
    private int ticks;

    public int asked;
    public int given;

    /** A successful delivery, regardless of which aid planner fulfilled it. */
    public void recordDelivery(String item, String name) {
        given++;
        debug = "gave " + item + " to " + name;
    }
    public String debug = "";

    public ItemAid(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    public static String key(Item item) {
        ResourceLocation k = ForgeRegistries.ITEMS.getKey(item);
        return k == null ? "minecraft:air" : k.toString();
    }

    private long now() {
        return self.level().getGameTime();
    }

    // ------------------------------------------------------------------ asking

    /** Ask the others for {@code item} (needed for what we are about to do). At most once a minute per item. */
    public boolean need(Item item, int count) {
        long now = now();
        String k = key(item);
        Long last = lastAsked.get(k);
        if (self.isCreative() || last != null && now - last < 1200) {
            return false;
        }
        com.rlclones.ai.civilization.CivicWork.post(self, k, Math.max(1, Math.min(64, count)));
        lastAsked.put(k, now);
        asked++;
        int x = Mth.floor(self.getX());
        int y = Mth.floor(self.getY());
        int z = Mth.floor(self.getZ());
        debug = "asked " + k;
        Chat.say(self, Component.translatable("rlclones.chat.need", new ItemStack(item).getHoverName(), count), "NEED " + k + " " + count + " " + x + " " + y + " " + z);
        return true;
    }

    /** A friend said it is on its way with {@code item}. */
    public boolean helpComing(Item item) {
        Long t = coming.get(key(item));
        return t != null && now() - t < 900;
    }

    private int fetched = -1;

    /** Something tossed to us, or of the kind we asked for, that lies on the ground close by. Each is gone for once: a full pack must not hold us here. */
    @Nullable
    public ItemEntity delivery() {
        long now = now();
        for (Map.Entry<Integer, UUID> g : GIFTS.entrySet()) { // (food too, which is asked for elsewhere)
            if (g.getValue().equals(self.getUUID()) && g.getKey() != fetched && self.level().getEntity(g.getKey()) instanceof ItemEntity e && e.distanceTo(self) < 6) {
                return e;
            }
        }
        if (lastAsked.values().stream().noneMatch(t -> now - t < 2400)) {
            return null;
        }
        for (ItemEntity e : self.level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(6))) {
            for (Map.Entry<String, Long> a : lastAsked.entrySet()) {
                if (e.getId() != fetched && now - a.getValue() < 2400 && matches(e.getItem(), a.getKey()) && !giftForOther(e, self)) {
                    return e;
                }
            }
        }
        return null;
    }

    public void fetching(ItemEntity e) {
        fetched = e.getId();
    }

    /** "NEED item n x y z" / "GIVE name item". Returns true if it was such a line. */
    public boolean onChat(ServerPlayer sender, String text, long now) {
        String[] p = text.split(" ");
        if (text.startsWith("NEED ")) {
            if (p.length >= 3 && sender != self) {
                int n = 1;
                try {
                    n = Math.max(1, Math.min(64, Integer.parseInt(p[2])));
                } catch (NumberFormatException ignored) {
                }
                asks.removeIf(a -> a.from.equals(sender.getUUID()) && a.item.equals(p[1]));
                asks.add(new Ask(sender.getUUID(), sender.getGameProfile().getName(), p[1], n, now));
                while (asks.size() > 8) {
                    asks.remove(0);
                }
            }
            return true;
        }
        if (text.startsWith("DIGGING ") && p.length >= 2 && sender != self && !self.isCreative()) {
            offerPickaxe(sender, p[1], now);
            return true;
        }
        if (text.startsWith("GIVE ")) {
            if (p.length >= 3) {
                if (p[1].equals(self.getGameProfile().getName())) {
                    coming.put(p[2], now);
                }
                asks.removeIf(a -> a.name.equals(p[1]) && a.item.equals(p[2])); // somebody else is bringing it already
            }
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ digging

    public static int bestPickTier(Player p) {
        int t = -1;
        for (ItemStack s : p.getInventory().items) {
            if (s.getItem() instanceof PickaxeItem pi) {
                t = Math.max(t, pi.getTier().getLevel());
            }
        }
        return t;
    }

    /** Say what we dig with, so a friend with a better pickaxe can bring it (every 600 ticks while on the stairs / shaft). */
    public void announceDigging() {
        Chat.say(self, Component.literal("DIGGING"), "DIGGING " + bestPickTier(self));
    }

    /** R-27: a digger within 16 blocks digs with a worse pickaxe than our best, and we are not digging ourselves: bring ours. */
    private void offerPickaxe(ServerPlayer digger, String tier, long now) {
        var ctl = self.controller();
        var o = ctl == null ? null : ctl.option();
        if (o == com.rlclones.ai.strategy.Option.STAIRS || o == com.rlclones.ai.strategy.Option.SHAFT || o == com.rlclones.ai.strategy.Option.MINE
                || o == com.rlclones.ai.strategy.Option.QUARRY || digger.distanceTo(self) > 16) {
            return;
        }
        int theirs;
        try {
            theirs = Integer.parseInt(tier);
        } catch (NumberFormatException e) {
            return;
        }
        Item best = null;
        for (ItemStack s : self.getInventory().items) {
            if (s.getItem() instanceof PickaxeItem pi && pi.getTier().getLevel() > theirs
                    && (best == null || pi.getTier().getLevel() > ((PickaxeItem) best).getTier().getLevel())) {
                best = pi;
            }
        }
        Long before = lentTo.get(digger.getUUID());
        if (best != null && (before == null || now - before > 6000)) { // (soak: two passed their only one to and fro, from one's hand into the other's, until one had starved)
            lentTo.put(digger.getUUID(), now);
            Ask a = new Ask(digger.getUUID(), digger.getGameProfile().getName(), key(best), 1, now);
            asks.removeIf(x -> x.from.equals(a.from) && x.item.equals(a.item));
            asks.add(a);
            offered.add(a);
        }
    }

    // ------------------------------------------------------------------ giving

    private static boolean sameToolClass(Item a, Item b) {
        return a instanceof PickaxeItem && b instanceof PickaxeItem || a instanceof HoeItem && b instanceof HoeItem
                || a instanceof AxeItem && b instanceof AxeItem || a instanceof ShovelItem && b instanceof ShovelItem
                || a instanceof SwordItem && b instanceof SwordItem;
    }

    /** Would {@code have} do for what was asked? A pickaxe at least as good does for a pickaxe, any log for a log... */
    public static boolean matches(ItemStack have, String want) {
        if (have.isEmpty()) {
            return false;
        }
        Item w = ASKED.get(want);
        if (w == null) {
            w = ForgeRegistries.ITEMS.getValue(new ResourceLocation(want));
            if (w == null) {
                w = Items.AIR;
            }
            if (ASKED.size() > 1000) {
                ASKED.clear(); // (anything can be asked for in chat)
            }
            ASKED.put(want, w);
        }
        if (w == Items.AIR) {
            return false;
        }
        if (have.is(w)) {
            return true;
        }
        if (w instanceof TieredItem wt && have.getItem() instanceof TieredItem ht && sameToolClass(w, have.getItem())) {
            return ht.getTier().getLevel() >= wt.getTier().getLevel();
        }
        for (TagKey<Item> tag : SAME_USE) {
            if (have.is(tag) && w.builtInRegistryHolder().is(tag)) {
                return true;
            }
        }
        return false;
    }

    /** How many of {@code want} this player can spare: tools beyond the one it keeps, materials beyond a reserve. */
    public static int spare(Player p, String want) {
        int n = 0;
        boolean tool = false;
        for (ItemStack s : p.getInventory().items) {
            if (matches(s, want)) {
                n += s.getCount();
                tool |= s.getMaxStackSize() == 1;
            }
        }
        return Math.max(0, n - (tool ? 1 : 8));
    }

    @Nullable
    private Player online(UUID id) {
        if (self.getServer() == null) {
            return null;
        }
        Player p = self.getServer().getPlayerList().getPlayer(id);
        return p != null && p.isAlive() && p.level() == self.level() ? p : null;
    }

    private static boolean has(Player p, String want) {
        for (ItemStack s : p.getInventory().items) {
            if (matches(s, want)) {
                return true;
            }
        }
        return false;
    }

    /** The nearest ask we can answer (the asker still without it, we with some to spare). */
    @Nullable
    private Ask pick() {
        long now = now();
        asks.removeIf(a -> now - a.tick > 2400);
        Ask best = null;
        double bestD = Double.MAX_VALUE;
        for (Ask a : asks) {
            Player p = online(a.from);
            if (com.rlclones.ai.civilization.CivicWork.handledByBoard(self, a.from, a.item)) continue;
            if (p == null || p.distanceTo(self) > 64 || has(p, a.item) || spare(self, a.item) <= 0 && !offered.contains(a)) {
                continue;
            }
            double d = p.distanceTo(self);
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        return best;
    }

    public boolean canHelp() {
        return !self.isCreative() && !asks.isEmpty() && pick() != null;
    }

    public void begin() {
        helping = pick();
        ticks = 0;
        motor.resetStuck();
        if (helping != null) {
            Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation(helping.item));
            Chat.say(self, Component.translatable("rlclones.chat.give", helping.name, it == null ? Component.literal(helping.item) : new ItemStack(it).getHoverName()),
                    "GIVE " + helping.name + " " + helping.item);
        }
    }

    /** Walk over to whoever asked and toss it to them (the worst of our tools that will do, or what we can spare). */
    public Status helpTick() {
        Ask a = helping;
        Player p = a == null ? null : online(a.from);
        if (p == null || ++ticks > 1800 || has(p, a.item)) {
            asks.remove(a);
            return Status.FAILED;
        }
        if (p.distanceTo(self) > 2.5) {
            motor.navigate(p.position(), 1.5, p.distanceTo(self) > 10);
            if (motor.stuckCount() > 8) {
                asks.remove(a);
                return Status.FAILED;
            }
            return Status.WORKING;
        }
        motor.stop();
        Vec3 to = p.position().subtract(self.getEyePosition());
        float yaw = (float) Math.toDegrees(Mth.atan2(to.z, to.x)) - 90.0F;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setXRot(30f);
        int give = Math.min(a.count, Math.max(spare(self, a.item), offered.contains(a) ? 1 : 0));
        var inv = self.getInventory();
        // tools: hand over the worst one that will do and keep the best
        int worst = -1;
        int worstTier = Integer.MAX_VALUE;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.getMaxStackSize() == 1 && matches(s, a.item)) {
                int tier = s.getItem() instanceof TieredItem t ? t.getTier().getLevel() : 0;
                if (tier < worstTier) {
                    worstTier = tier;
                    worst = i;
                }
            }
        }
        if (give <= 0) {
            asks.remove(a);
            offered.remove(a);
            helping = null;
            return Status.FAILED;
        }
        if (worst >= 0) {
            gift(self.drop(inv.items.get(worst).split(1), false, true), a.from);
        } else {
            for (int i = 0; i < inv.items.size() && give > 0; i++) {
                ItemStack s = inv.items.get(i);
                if (matches(s, a.item)) {
                    int n = Math.min(give, s.getCount());
                    gift(self.drop(s.split(n), false, true), a.from);
                    give -= n;
                }
            }
        }
        recordDelivery(a.item, a.name);
        if (p instanceof ClonePlayer other && other.controller() != null) {
            other.controller().foodAid().thank(self.getUUID(), 2f); // they know who brought it
        }
        asks.remove(a);
        offered.remove(a);
        helping = null;
        return Status.DONE;
    }

    /** Items tossed to a friend (entity id -> who it is for): nobody else picks them up (the giver least of all). */
    private static final Map<Integer, UUID> GIFTS = new HashMap<>();

    public static void gift(@Nullable ItemEntity e, UUID to) {
        if (e != null) {
            e.setTarget(to);
            if (GIFTS.size() > 256) {
                GIFTS.clear();
            }
            GIFTS.put(e.getId(), to);
        }
    }

    /** Is this item on the ground meant for somebody else? */
    public static boolean giftForOther(net.minecraft.world.entity.Entity e, Player p) {
        UUID to = GIFTS.get(e.getId());
        return to != null && !to.equals(p.getUUID());
    }

    public String state() {
        return "asks=" + asks.size() + " asked=" + lastAsked.keySet() + " coming=" + coming.keySet() + " " + debug;
    }
}
