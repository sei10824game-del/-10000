package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.clone.Bases;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Chests: rummaging through stray (dungeon / village / shipwreck...) chests, keeping a home base with storage chests,
 * depositing what cannot be used right now and fetching it back when it is needed. Every chest action is reported in
 * chat with the coordinates and the items, so other clones (and players) know what is where.
 */
public final class Storage {
    public enum Mode {LOOT, STORE, FETCH}

    public enum Status {WORKING, DONE, FAILED}

    private final ServerPlayer self;
    private final Motor motor;
    private final Perception perception;
    private final Crafting crafting;
    private final Builder builder;

    private Predicate<ItemStack> supplyWanted;
    private int supplyRemaining;
    private final Set<BlockPos> supplyVisited = new HashSet<>();
    private Mode mode;
    private int stage;
    private int ticks;
    @Nullable
    private BlockPos chest;
    @Nullable
    private Bases.Base base;
    private int openTries;
    private final Set<BlockPos> looted = new HashSet<>();
    private final Map<BlockPos, Boolean> strayCache = new HashMap<>();
    private final Set<BlockPos> fullChests = new HashSet<>();
    /** Stacks thrown away instead of stored (diagnostics). */
    public int discarded;
    /** A chest was wanted (all full) and there was no wood to make one: wood is fetched first. */
    private boolean chestWoodShort;

    public boolean chestWoodShort() {
        return chestWoodShort && count(Items.CHEST) == 0 && !hasChestOrMaterial();
    }
    /** Chests that could not be reached / opened; not tried again for a while. */
    private final com.rlclones.ai.util.Avoided unreachable = new com.rlclones.ai.util.Avoided();

    public int deposits;
    public int withdrawals;
    public int lootings;

    public Storage(ServerPlayer self, Motor motor, Perception perception, Crafting crafting) {
        this.self = self;
        this.motor = motor;
        this.perception = perception;
        this.crafting = crafting;
        this.builder = new Builder(self, motor);
    }

    public Builder builder() {
        return builder;
    }

    // ================================================================== policy: what do I need?

    public static boolean isSeed(ItemStack s) {
        return s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof CropBlock;
    }

    private static final Set<Item> KEEP = Set.of(Items.STICK, Items.COAL, Items.CHARCOAL, Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND,
            Items.RAW_IRON, Items.RAW_GOLD, Items.TORCH, Items.ELYTRA, Items.FIREWORK_ROCKET, Items.TOTEM_OF_UNDYING, Items.ENDER_PEARL, Items.ENDER_EYE, Items.BLAZE_ROD, Items.BLAZE_POWDER, Items.OBSIDIAN, Items.FLINT,
            Items.CRAFTING_TABLE, Items.FURNACE, Items.CHEST, Items.BUCKET, Items.WATER_BUCKET, Items.FLINT_AND_STEEL, Items.NETHERITE_INGOT);

    private static int toolKind(Item it) {
        if (it instanceof PickaxeItem) {
            return 0;
        }
        if (it instanceof AxeItem) {
            return 1;
        }
        if (it instanceof ShovelItem) {
            return 2;
        }
        if (it instanceof HoeItem) {
            return 3;
        }
        return -1;
    }

    /**
     * Surplus that is not worth a chest slot (it was filling the chests: dozens of wooden swords, hoes, spare stone tools): a cheap tool or sword
     * (wood, gold, stone) that is not the best one the clone has, and junk blocks. Thrown away instead of stored. Returns how many stacks.
     */
    public static int discardWorthless(Player p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i : unneededSlots(p)) {
            ItemStack s = inv.items.get(i);
            Item it = s.getItem();
            boolean cheapTool = it instanceof TieredItem t && t.getTier().getLevel() <= 1 && !s.isEnchanted();
            boolean junkBlock = StairMining.isJunk(it);
            if (cheapTool || junkBlock) {
                inv.items.set(i, ItemStack.EMPTY);
                n++;
            }
        }
        return n;
    }

    /** Room for one more thing in a full bag: the cheapest stack that is not needed goes on the ground. */
    static boolean throwOut(Player p) {
        List<ItemStack> items = p.getInventory().items;
        int least = unneededSlots(p).stream().min(java.util.Comparator.comparingDouble(i -> ItemValue.of(p, items.get(i)) * items.get(i).getCount())).orElse(-1);
        if (least < 0) {
            return false;
        }
        p.drop(items.set(least, ItemStack.EMPTY), false, true);
        return true;
    }

    /** Inventory slots holding things this clone cannot use right now (seeds surplus, duplicate weapons / gear, junk). */
    public static List<Integer> unneededSlots(Player p) {
        Inventory inv = p.getInventory();
        List<Integer> out = new ArrayList<>();
        int weapon = Equipment.bestWeaponSlot(p);
        int ranged = Equipment.rangedSlot(p);
        for (int i = 0; ranged < 0 && i < inv.items.size(); i++) {
            ranged = Equipment.isLauncher(inv.items.get(i)) ? i : -1; // (no arrows just now: they come again, a bow does not)
        }
        int[] bestTool = {-1, -1, -1, -1};
        int[] bestTier = {-1, -1, -1, -1};
        for (int i = 0; i < inv.items.size(); i++) {
            Item it = inv.items.get(i).getItem();
            int k = toolKind(it);
            if (k >= 0 && it instanceof TieredItem t && t.getTier().getLevel() > bestTier[k]) {
                bestTier[k] = t.getTier().getLevel();
                bestTool[k] = i;
            }
        }
        Map<EquipmentSlot, Integer> bestArmor = new HashMap<>();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).getItem() instanceof ArmorItem a) {
                Integer cur = bestArmor.get(a.getEquipmentSlot());
                if (cur == null || Equipment.armorScore(inv.items.get(i)) > Equipment.armorScore(inv.items.get(cur))) {
                    bestArmor.put(a.getEquipmentSlot(), i);
                }
            }
        }
        boolean launcher = ranged >= 0 && Equipment.isLauncher(inv.items.get(ranged));
        boolean offShield = p.getOffhandItem().getItem() instanceof ShieldItem;
        int food = 0;
        int seeds = 0;
        int blocks = 0;
        int wood = 0;
        boolean boat = false;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.isEmpty() || i == weapon || i == ranged || i == inv.selected) {
                continue;
            }
            if (!boat && s.getItem() instanceof net.minecraft.world.item.BoatItem) {
                boat = true; // (one: the next water comes)
                continue;
            }
            Item it = s.getItem();
            int k = toolKind(it);
            if (k >= 0) {
                if (i != bestTool[k]) {
                    out.add(i);
                }
            } else if (it instanceof ArmorItem a) {
                ItemStack worn = p.getItemBySlot(a.getEquipmentSlot());
                double wornDef = Equipment.armorScore(worn);
                if (it != Items.GOLDEN_BOOTS /* (kept for the piglins) */ && (bestArmor.get(a.getEquipmentSlot()) != i || Equipment.armorScore(s) <= wornDef)) {
                    out.add(i);
                }
            } else if (it instanceof ShieldItem) {
                if (offShield) {
                    out.add(i);
                } else {
                    offShield = true;
                }
            } else if (Equipment.attackDamage(s) >= 3.0 || Equipment.rangedKind(s) != Equipment.RangedKind.NONE) {
                if (!Equipment.isSpecialWeapon(s)) {
                    out.add(i); // surplus weapon of a kind we already carry a better one of
                }
            } else if (s.isEdible()) {
                if (Equipment.foodScore(p, s) > 0 && food < 3) {
                    food++;
                } else {
                    out.add(i);
                }
            } else if (isSeed(s)) {
                if (seeds++ >= 1) {
                    out.add(i);
                }
            } else if (s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS)) {
                wood += s.getCount();
                if (wood > 64) {
                    out.add(i);
                }
            } else if (Equipment.isPillarBlock(s)) {
                blocks += s.getCount();
                if (blocks > 128) {
                    out.add(i);
                }
            } else if (s.is(Items.ARROW) || s.is(Items.SPECTRAL_ARROW) || s.is(Items.TIPPED_ARROW)) {
                if (!launcher) {
                    out.add(i);
                }
            } else if (Crafting.modGearMaterial(p, s) && p.getInventory().countItem(it) <= 64) {
                // Materials for any craftable armor/tool upgrade are useful, regardless of namespace.
            } else if ((s.is(Items.IRON_INGOT) || s.is(Items.DIAMOND)) && Progression.need(p) == Progression.Need.NONE) {
                out.add(i);
            } else if (!KEEP.contains(it)) {
                out.add(i);
            }
        }
        return out;
    }

    private static int freeSlots(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) {
            if (s.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    /** At most one free slot and three or more slots of things not needed. */
    public static boolean bagFull(Player p) {
        return freeSlots(p) <= 1 && unneededSlots(p).size() >= 3;
    }

    public static boolean needsStore(Player p) {
        int unneeded = unneededSlots(p).size();
        return unneeded >= 5 || (unneeded >= 1 && freeSlots(p) <= 3);
    }

    /** Things worth fetching from a base chest (better gear than carried, food when there is none...). */
    public static Predicate<ItemStack> wants(Player p) {
        double weapon = Equipment.attackDamage(p.getMainHandItem());
        int w = Equipment.bestWeaponSlot(p);
        if (w >= 0) {
            weapon = Math.max(weapon, Equipment.attackDamage(p.getInventory().items.get(w)));
        }
        double bestWeapon = weapon;
        boolean hasPick = false;
        boolean hasFood = false;
        int blocks = 0;
        for (ItemStack s : p.getInventory().items) {
            hasPick |= s.getItem() instanceof PickaxeItem;
            hasFood |= Equipment.foodScore(p, s) > 0;
            if (Equipment.isPillarBlock(s)) {
                blocks += s.getCount();
            }
        }
        boolean needPick = !hasPick;
        boolean needFood = !hasFood && p.getFoodData().getFoodLevel() <= 16;
        boolean needBlocks = blocks < 8;
        Progression.Need need = Progression.need(p);
        boolean hasShield = p.getOffhandItem().getItem() instanceof ShieldItem;
        return s -> {
            if (s.isEmpty()) {
                return false;
            }
            Item it = s.getItem();
            if (Crafting.modGearMaterial(p, s)) {
                return p.getInventory().countItem(it) < 32; // the ingots for the gear a mod adds: fetched from the chest
            }
            if (it instanceof ArmorItem a) {
                return Crafting.armorImproves(p, s);
            }
            if (Equipment.attackDamage(s) > bestWeapon + 0.5 && !(it instanceof PickaxeItem) && !(it instanceof ShovelItem) && !(it instanceof HoeItem)) {
                return true;
            }
            if (needPick && it instanceof PickaxeItem) {
                return true;
            }
            if (!hasShield && it instanceof ShieldItem) {
                return true;
            }
            if (needFood && Equipment.foodScore(p, s) > 0) {
                return true;
            }
            if (s.is(Items.IRON_INGOT) && need == Progression.Need.IRON || s.is(Items.DIAMOND) && need == Progression.Need.DIAMOND) {
                return true; // what the base chest holds of the gear's material
            }
            return needBlocks && Equipment.isPillarBlock(s);
        };
    }

    // ================================================================== what is available

    @Nullable
    private BlockPos fetchableChest() {
        return fetchableChest(supplyWanted != null ? supplyWanted : wants(self));
    }

    public boolean armorSuppliesAvailable() {
        return fetchableChest(stack -> Crafting.armorImproves(self, stack)
                || self.getInventory().countItem(stack.getItem()) < 32 && Crafting.armorMaterial(self, stack)) != null;
    }

    private BlockPos fetchableChest(Predicate<ItemStack> want) {
        Bases bases = Bases.get(self.getServer());
        BlockPos best = null;
        double bestD = 128;
        for (Bases.Base b : bases.bases) {
            if (b.dimension != self.level().dimension()) {
                continue;
            }
            for (BlockPos c : b.chests) {
                double d = Vec3.atCenterOf(c).distanceTo(self.position());
                if (d >= bestD || supplyWanted != null && supplyVisited.contains(c) || blocked(c) || !WorkReservations.available(self.serverLevel(), c, self.getUUID(), self.level().getGameTime())) {
                    continue;
                }
                for (var e : bases.itemContents(b.dimension, c).entrySet()) {
                    Item item = e.getKey();
                    if (item != null && want.test(new ItemStack(item))
                            && (supplyWanted == null || !FoodAid.goodFood(new ItemStack(item)) || e.getValue() > FoodAid.RESERVE)) {
                        bestD = d;
                        best = c;
                        break;
                    }
                }
            }
        }
        return best;
    }

    public boolean canFetch() {
        return fetchableChest() != null;
    }

    /** A stray chest: generated loot (loot table still attached) or inside a structure, and not one of our bases. */
    private static boolean spawnerNear(ServerLevel level, BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-10, -4, -10), p.offset(10, 4, 10))) {
            if (level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.SPAWNER)) {
                return true;
            }
        }
        return false;
    }

    private boolean isStray(BlockPos pos) {
        ServerLevel level = self.serverLevel();
        if (Bases.get(self.getServer()).isBaseChest(level.dimension(), pos)) {
            return false;
        }
        return strayCache.computeIfAbsent(pos.immutable(), p -> {
            BlockEntity be = level.getBlockEntity(p);
            if (!(be instanceof RandomizableContainerBlockEntity)) {
                return false;
            }
            CompoundTag tag = be.saveWithoutMetadata();
            if (tag.contains("LootTable")) {
                return true;
            }
            // (a chest opened once has lost its loot table: one in a dungeon, by a spawner, is still nobody's)
            return !level.structureManager().getAllStructuresAt(p).isEmpty() || spawnerNear(level, p);
        });
    }

    @Nullable
    private BlockPos strayChest() {
        BlockPos best = null;
        double bestD = 32 * 32;
        for (Map.Entry<BlockPos, Perception.BlockKind> e : perception.blocks().entrySet()) {
            if (e.getValue() != Perception.BlockKind.CHEST || looted.contains(e.getKey()) || blocked(e.getKey()) || !WorkReservations.available(self.serverLevel(), e.getKey(), self.getUUID(), self.level().getGameTime())) {
                continue;
            }
            double d = e.getKey().distToCenterSqr(self.position());
            if (d < bestD && isStray(e.getKey())) {
                bestD = d;
                best = e.getKey();
            }
        }
        return best;
    }

    public boolean canLoot() {
        return freeSlots(self) >= 2 && strayChest() != null;
    }

    /**
     * No base within reach and plenty to build one from: a house is wanted even if there is nothing to put away yet (the soak gave clones endless
     * wood and nobody built anything: storing is what starts a base, and nothing needed storing).
     */
    public boolean homeWanted() {
        return Config.get(Config.ALLOW_BLOCK_PLACING, true) && !self.isCreative() && Builder.buildingBlocks(self) >= Builder.BLOCKS
                && Bases.get(self.getServer()).nearest(self.level().dimension(), self.position(), 96) == null;
    }

    public boolean canStore() {
        if (homeWanted()) {
            return true;
        }
        if (!needsStore(self)) {
            return false;
        }
        if (Bases.get(self.getServer()).nearest(self.level().dimension(), self.position(), 96) != null) {
            return true;
        }
        return hasChestOrMaterial() && Config.get(Config.ALLOW_BLOCK_PLACING, true);
    }

    private boolean hasChestOrMaterial() {
        int planks = 0;
        int need = self.getInventory().countItem(Items.CRAFTING_TABLE) > 0
                || Senses.nearestBlock(perception, self, Perception.BlockKind.TABLE, 24) != null ? 8 : 12;
        int logs = 0;
        for (ItemStack s : self.getInventory().items) {
            if (s.is(Items.CHEST)) {
                return true;
            }
            if (s.is(ItemTags.PLANKS)) {
                planks += s.getCount();
            }
            if (s.is(ItemTags.LOGS)) {
                logs += s.getCount();
            }
        }
        return planks + logs * 4 >= need;
    }

    // ================================================================== execution

    private boolean blocked(BlockPos pos) {
        return unreachable.contains(pos, self.level().getGameTime());
    }

    public void begin(Mode mode) {
        WorkReservations.release(self.serverLevel(), self.getUUID());
        if (self.containerMenu != self.inventoryMenu) {
            self.closeContainer();
        }
        supplyWanted = null;
        supplyRemaining = 0;
        supplyVisited.clear();
        this.mode = mode;
        stage = 0;
        ticks = 0;
        chest = null;
        base = null;
        openTries = 0;
        claimFailed = false;
        crafting.forcedTarget = null;
    }

    /** Use known shared chests and the ordinary visit/open path for a delivery. */
    public boolean canSupply(Predicate<ItemStack> wanted) {
        Predicate<ItemStack> previous = supplyWanted;
        supplyWanted = wanted;
        try { return fetchableChest() != null; }
        finally { supplyWanted = previous; }
    }

    public void beginSupply(Predicate<ItemStack> wanted, int count) {
        begin(Mode.FETCH);
        supplyWanted = wanted;
        supplyRemaining = Math.max(1, Math.min(64, count));
    }

    public void reset() {
        WorkReservations.release(self.serverLevel(), self.getUUID());
        if (self.containerMenu != self.inventoryMenu) {
            self.closeContainer();
        }
        crafting.forcedTarget = null;
        crafting.reset();
        stepOut = 0;
        mode = null;
        supplyWanted = null;
        supplyRemaining = 0;
        supplyVisited.clear();
    }

    public Status tick() {
        if (mode == null) {
            return Status.DONE;
        }
        if (++ticks > (mode == Mode.STORE ? 4800 : mode == Mode.FETCH ? 1200 : 800)) { // (a chest is at most 128 blocks away; the walk to one no way leads to took four minutes, over and over)
            if (chest != null) {
                unreachable.add(chest, self.level().getGameTime());
            }
            reset();
            return Status.FAILED;
        }
        Status s = switch (mode) {
            case LOOT -> lootTick();
            case STORE -> storeTick();
            case FETCH -> fetchTick();
        };
        if (s == Status.FAILED && chest != null) {
            unreachable.add(chest, self.level().getGameTime());
        }
        if (s != Status.WORKING) {
            reset();
        }
        return s;
    }

    private Status lootTick() {
        if (chest == null) {
            chest = strayChest();
            if (chest == null) {
                return Status.DONE;
            }
        }
        BlockPos target = chest;
        Status s = visit(target, menu -> {
            Map<Item, Integer> before = snapshot();
            for (Slot slot : containerSlots(menu)) {
                if (!slot.getItem().isEmpty() && freeSlots(self) > 0) {
                    menu.clicked(slot.index, 0, ClickType.QUICK_MOVE, self);
                }
            }
            looted.add(target);
            lootings++;
            report("LOOT", "rlclones.chat.loot", target, diff(snapshot(), before));
        });
        return s;
    }

    private int roomFor(ItemStack incoming) {
        int room=0,limit=Math.min(incoming.getMaxStackSize(),self.getInventory().getMaxStackSize());
        for(var stack:self.getInventory().items) {
            if(stack.isEmpty())room+=limit;
            else if(ItemStack.isSameItemSameTags(stack,incoming))room+=Math.max(0,limit-stack.getCount());
        }
        return room;
    }
    private boolean supplyRoom() {
        if(freeSlots(self)>0)return true;
        for(var stack:self.getInventory().items)if(supplyWanted.test(stack)&&stack.getCount()<stack.getMaxStackSize())return true;
        return false;
    }

    private Status fetchTick() {
        if (chest == null) {
            chest = fetchableChest();
            if (chest == null) {
                return Status.DONE;
            }
        }
        BlockPos target = chest;
        Status status = visit(target, menu -> {
            Map<Item, Integer> before = snapshot();
            for (Slot slot : containerSlots(menu)) {
                if (supplyWanted != null) {
                    if (supplyRemaining <= 0 || !supplyWanted.test(slot.getItem())) continue;
                    int reserve = FoodAid.goodFood(slot.getItem()) ? FoodAid.RESERVE : 0;
                    int amount = Math.min(roomFor(slot.getItem()), Math.min(supplyRemaining, Math.max(0, slot.getItem().getCount() - reserve)));
                    if (amount == 0) continue;
                    ItemStack taken = slot.safeTake(amount, amount, self);
                    int extracted = taken.getCount();
                    self.getInventory().add(taken);
                    int remainder = taken.getCount();
                    if (!taken.isEmpty()) slot.safeInsert(taken);
                    supplyRemaining -= extracted - remainder;
                    menu.broadcastChanges();
                    continue;
                }
                if (!slot.getItem().isEmpty() && wants(self).test(slot.getItem()) && freeSlots(self) > 0) {
                    menu.clicked(slot.index, 0, ClickType.QUICK_MOVE, self);
                    Equipment.manage(self, true);
                }
            }
            withdrawals++;
            report("WITHDRAW", "rlclones.chat.withdraw", target, diff(snapshot(), before));
        });
        if(status==Status.DONE && supplyWanted!=null && supplyRemaining>0) {
            supplyVisited.add(target.immutable());
            chest=fetchableChest();
            if(chest!=null && supplyRoom())return Status.WORKING;
        }
        return status;
    }

    /** Stage changes while storing (diagnostics). */
    public String stageLog = "";
    private int loggedStage = -1;

    private Status storeTick() {
        if (stage != loggedStage && stageLog.length() < 200) {
            stageLog += " " + stage;
            loggedStage = stage;
        }
        Bases bases = Bases.get(self.getServer());
        switch (stage) {
            case 0 -> {
                base = bases.nearest(self.level().dimension(), self.position(), 96);
                if (base != null) {
                    stage = 3; // there is already a base around: make it ours too
                    return Status.WORKING;
                }
                if (count(Items.CHEST) == 0) {
                    stage = 5; // craft the storage chest first, out here in the open
                    return Status.WORKING;
                }
                BlockPos home = claimFailed ? null : strayBuilding(bases);
                if (home == null && !claimFailed) {
                    claimDebug = "no empty building around";
                }
                if (home != null) {
                    claimSpot = home; // a house standing empty nearby: move in instead of building one
                    claimTicks = 0;
                    openTries = 0;
                    motor.resetStuck();
                    stage = 20;
                    return Status.WORKING;
                }
                List<BlockPos> avoid = new ArrayList<>();
                for (Bases.Base b : bases.bases) {
                    avoid.add(b.center);
                }
                BlockPos site = Builder.buildingBlocks(self) >= Builder.BLOCKS ? Builder.findSite(self, avoid) : null;
                if (site != null) {
                    builder.start(site);
                    stage = 1;
                } else {
                    stage = 10; // not enough to build a house: a simple chest stash
                    openTries = 0;
                }
                return Status.WORKING;
            }
            case 1 -> {
                Builder.Status b = builder.tick();
                if (b == Builder.Status.DONE || (b == Builder.Status.FAILED && builder.placed >= 30)) {
                    base = bases.addOwned(self.level().dimension(), builder.center(), self);
                    report("BASE", "rlclones.chat.base", builder.center(), Map.of());
                    stage = 2;
                    openTries = 0;
                } else if (b == Builder.Status.FAILED) {
                    stage = 10;
                    openTries = 0;
                }
                return Status.WORKING;
            }
            case 20 -> {
                BlockPos home = claimSpot;
                if (++claimTicks > 400 || motor.stuckCount() > 6) {
                    badBuildings.add(home);
                    claimFailed = true;
                    claimDebug = "could not get into " + home.toShortString();
                    stage = 0;
                    return Status.WORKING;
                }
                Vec3 inside = Vec3.atBottomCenterOf(home);
                double off = Motor.horizontalDistance(self.position(), inside);
                if (off > 1.0 || Math.abs(self.getY() - home.getY()) > 0.9) {
                    motor.navigate(inside, 0.5, false);
                    return Status.WORKING;
                }
                if (off > 0.25) {
                    motor.moveToward(inside); // right in the middle: the chest goes beside us, not into us
                    motor.sneak(true);
                    return Status.WORKING;
                }
                motor.stop();
                BlockPos spot = chestSpotInside(home);
                if (spot == null) {
                    badBuildings.add(home);
                    claimFailed = true;
                    claimDebug = "no room for a chest in " + home.toShortString();
                    stage = 0;
                    return Status.WORKING;
                }
                Equipment.select(self, slotOf(Items.CHEST));
                if (motor.placeBlockAt(spot)) {
                    base = bases.addOwned(self.level().dimension(), home, self);
                    report("BASE", "rlclones.chat.base", home, Map.of());
                    bases.addChest(base, spot);
                    perception.noteBlock(spot);
                    Equipment.manage(self, true);
                    buildingsClaimed++;
                    claimDebug = "moved into " + home.toShortString() + " chest " + spot.toShortString();
                    stage = 3;
                } else if (++openTries > 40) {
                    badBuildings.add(home);
                    claimFailed = true;
                    claimDebug = "the chest would not go down at " + spot.toShortString() + " from " + self.position();
                    stage = 0;
                }
                return Status.WORKING;
            }
            case 5 -> {
                if (craftChest()) {
                    stage = 0;
                    openTries = 0;
                } else if (crafting.forcedTarget == null) {
                    return Status.FAILED;
                }
                return Status.WORKING;
            }
            case 2, 10 -> {
                // get a chest (craft one through the crafting UI if needed) and put it down
                if (count(Items.CHEST) == 0) {
                    // (three blocks, not four: the walk is over 0.8 short of its goal, and there it stood until the job timed out. Nor for ever where another house is in the way.)
                    if (stage == 2 && Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(base.center)) < 3 && ++stepOut < 100) {
                        // step out of the hut first so the crafting table does not end up in the doorway
                        motor.navigate(Vec3.atBottomCenterOf(base.center.offset(0, 0, -4)), 0.8, false);
                        return motor.stuckCount() > 6 ? Status.FAILED : Status.WORKING;
                    }
                    if (!craftChest() && crafting.forcedTarget == null) {
                        return stage == 10 ? Status.FAILED : Status.DONE;
                    }
                    return Status.WORKING;
                }
                crafting.forcedTarget = null;
                BlockPos spot = stage == 2 ? freeChestSpot(base) : strayStashSpot();
                if (spot == null) {
                    return Status.FAILED;
                }
                if (stage == 2 && self.getEyePosition().distanceTo(Vec3.atCenterOf(spot)) > Motor.BLOCK_REACH - 0.5) {
                    motor.navigate(Vec3.atBottomCenterOf(base.center), 0.5, false);
                    return motor.stuckCount() > 6 ? Status.FAILED : Status.WORKING;
                }
                // beside a single chest, facing the way it faces: the two become one large chest (the soak left chests strewn about in heaps)
                BlockPos merge = mergeSpot();
                if (merge != null) {
                    spot = merge;
                    Vec3 stand = Vec3.atBottomCenterOf(merge.relative(mergeFacing, 2)); // in front of where it goes, looking at it: it takes the same facing
                    if (Motor.horizontalDistance(self.position(), stand) > 0.9 && ++mergeTries < 200) {
                        motor.navigate(stand, 0.6, false);
                        return Status.WORKING;
                    }
                }
                Equipment.select(self, slotOf(Items.CHEST));
                if (motor.placeBlockAt(spot)) {
                    if (merge != null) {
                        mergedChests++;
                    }
                    mergeTries = 0;
                    joinChests(spot);
                    if (stage == 10) {
                        base = bases.addOwned(self.level().dimension(), spot, self);
                        report("BASE", "rlclones.chat.base", spot, Map.of());
                    }
                    bases.addChest(base, spot);
                    perception.noteBlock(spot);
                    Equipment.manage(self, true);
                    stage = 3;
                } else if (++openTries > 40) {
                    return Status.FAILED;
                }
                return Status.WORKING;
            }
            default -> {
                if (base == null) {
                    return Status.FAILED;
                }
                discarded += discardWorthless(self);
                if (unneededSlots(self).isEmpty()) {
                    return Status.DONE;
                }
                if (chest == null) {
                    boolean busy = false;
                    for (BlockPos c : base.chests) {
                        if (!fullChests.contains(c) && self.level().getBlockState(c).getBlock() instanceof net.minecraft.world.level.block.ChestBlock) {
                            if (!WorkReservations.available(self.serverLevel(), c, self.getUUID(), self.level().getGameTime())) { busy = true; continue; }
                            chest = c;
                            break;
                        }
                    }
                    if (chest == null && busy) return Status.DONE; // another job, rather than an unnecessary chest

                    if (chest == null) {
                        // every chest full (or none yet): add one to the base
                        stage = 2;
                        openTries = 0;
                        return Status.WORKING;
                    }
                }
                BlockPos target = chest;
                Status s = visit(target, menu -> {
                    Map<Item, Integer> before = snapshot();
                    for (int idx : unneededSlots(self)) {
                        shiftClickInventorySlot(menu, idx);
                    }
                    Map<Item, Integer> moved = diff(before, snapshot());
                    if (!unneededSlots(self).isEmpty()) {
                        fullChests.add(target);
                    }
                    deposits++;
                    report("DEPOSIT", "rlclones.chat.deposit", target, moved);
                });
                if (s == Status.DONE) {
                    chest = null;
                    return unneededSlots(self).isEmpty() ? Status.DONE : Status.WORKING;
                }
                return s;
            }
        }
    }

    /**
     * Craft a chest through the crafting UI. Returns true once one is in the inventory; clears
     * {@code crafting.forcedTarget} when it cannot be made.
     */
    private boolean craftChest() {
        if (count(Items.CHEST) > 0) {
            crafting.forcedTarget = null;
            crafting.reset(); // closes the crafting table screen
            return true;
        }
        crafting.forcedTarget = Items.CHEST;
        if (crafting.tick() == Crafting.Status.DONE && count(Items.CHEST) == 0) {
            if (++openTries > 3) {
                crafting.forcedTarget = null;
                chestWoodShort = !hasChestOrMaterial(); // no wood for a chest: fetch some (the base has too few chests)
            }
        }
        return false;
    }

    private int stepOut;
    private int mergeTries;
    private net.minecraft.core.Direction mergeFacing = net.minecraft.core.Direction.NORTH;
    /** Chests that went down beside another to make a large one (tests). */
    public int mergedChests;

    /** A free cell beside a single chest within 10 blocks, on the side where a chest with the same facing joins it into a large chest. */
    @javax.annotation.Nullable
    private BlockPos mergeSpot() {
        ServerLevel level = self.serverLevel();
        BlockPos c = self.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-10, -2, -10), c.offset(10, 2, 10))) {
            var st = level.getBlockState(p);
            if (!st.is(net.minecraft.world.level.block.Blocks.CHEST) || st.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
                continue;
            }
            net.minecraft.core.Direction f = st.getValue(net.minecraft.world.level.block.ChestBlock.FACING);
            for (net.minecraft.core.Direction side : new net.minecraft.core.Direction[]{f.getClockWise(), f.getCounterClockWise()}) {
                BlockPos cell = p.relative(side);
                BlockPos front = cell.relative(f, 2);
                if (level.getBlockState(cell).canBeReplaced() && level.getBlockState(cell.above()).canBeReplaced()
                        && level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), net.minecraft.core.Direction.UP)
                        && level.getBlockState(cell.relative(side)).getBlock() != net.minecraft.world.level.block.Blocks.CHEST
                        && level.getBlockState(front).getCollisionShape(level, front).isEmpty()) {
                    mergeFacing = f;
                    return cell.immutable();
                }
            }
        }
        return null;
    }

    /**
     * A chest just put down beside a single chest that faces another way does not join it (only chests facing the same way do): turn it to face the
     * neighbour's way and make the two one large chest (the chests in the base stood side by side, every one facing differently).
     */
    private void joinChests(BlockPos spot) {
        ServerLevel level = self.serverLevel();
        var st = level.getBlockState(spot);
        if (!st.is(net.minecraft.world.level.block.Blocks.CHEST) || st.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
            return;
        }
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos np = spot.relative(d);
            var ns = level.getBlockState(np);
            if (!ns.is(net.minecraft.world.level.block.Blocks.CHEST) || ns.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
                continue;
            }
            net.minecraft.core.Direction f = ns.getValue(net.minecraft.world.level.block.ChestBlock.FACING);
            if (d.getAxis() == f.getAxis()) {
                continue; // in front of / behind it: not a side by side pair
            }
            boolean mine = d == f.getClockWise(); // the neighbour is on my clockwise side: I am the left half
            var type = mine ? net.minecraft.world.level.block.state.properties.ChestType.LEFT : net.minecraft.world.level.block.state.properties.ChestType.RIGHT;
            level.setBlock(spot, st.setValue(net.minecraft.world.level.block.ChestBlock.FACING, f).setValue(net.minecraft.world.level.block.ChestBlock.TYPE, type), 3);
            level.setBlock(np, ns.setValue(net.minecraft.world.level.block.ChestBlock.TYPE, type.getOpposite()), 3);
            mergedChests++;
            return;
        }
    }

    private BlockPos freeChestSpot(Bases.Base b) {
        BlockPos origin = b.center.offset(-2, 0, -2);
        for (BlockPos p : Builder.chestSpots(origin)) {
            if (self.level().getBlockState(p).canBeReplaced() && self.level().getBlockState(p.above()).canBeReplaced()) {
                return p;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ moving into a building found standing

    private boolean claimFailed;
    private BlockPos claimSpot;
    private int claimTicks;
    private final Set<BlockPos> badBuildings = new HashSet<>();
    public int buildingsClaimed;
    public String claimDebug = "";

    public int stage() {
        return stage;
    }

    /** Blocks people build with (not what the ground is made of). */
    private static boolean builtBlock(net.minecraft.world.level.block.state.BlockState st) {
        return st.is(net.minecraft.tags.BlockTags.PLANKS) || st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.STAIRS)
                || st.is(net.minecraft.tags.BlockTags.SLABS) || st.is(net.minecraft.tags.BlockTags.WALLS) || st.is(net.minecraft.tags.BlockTags.DOORS)
                || st.is(net.minecraft.tags.BlockTags.FENCES) || st.is(net.minecraft.tags.BlockTags.STONE_BRICKS) || st.is(net.minecraft.tags.BlockTags.TERRACOTTA)
                || st.is(net.minecraft.tags.BlockTags.WOOL) || st.is(net.minecraftforge.common.Tags.Blocks.GLASS) || st.is(net.minecraftforge.common.Tags.Blocks.GLASS_PANES)
                || st.is(net.minecraft.world.level.block.Blocks.COBBLESTONE) || st.is(net.minecraft.world.level.block.Blocks.MOSSY_COBBLESTONE)
                || st.is(net.minecraft.world.level.block.Blocks.BRICKS) || st.is(net.minecraft.world.level.block.Blocks.CUT_SANDSTONE)
                || st.is(net.minecraft.world.level.block.Blocks.SMOOTH_SANDSTONE) || st.is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE);
    }

    /** Can a person stand at {@code p} with a built roof overhead and built walls on at least three sides? */
    private boolean indoors(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty() || !level.getFluidState(p).isEmpty()) {
            return false;
        }
        boolean roof = false;
        for (int up = 2; up <= 5; up++) {
            var st = level.getBlockState(p.above(up));
            if (!st.isAir()) {
                roof = builtBlock(st);
                break;
            }
        }
        if (!roof) {
            return false;
        }
        int walls = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int i = 1; i <= 4; i++) {
                BlockPos q = p.relative(d, i);
                var st = level.getBlockState(q);
                var st2 = level.getBlockState(q.above());
                if (!st.getCollisionShape(level, q).isEmpty() || !st2.getCollisionShape(level, q.above()).isEmpty() || st.is(net.minecraft.tags.BlockTags.DOORS)) {
                    if (builtBlock(st) || builtBlock(st2)) {
                        walls++;
                    }
                    break;
                }
            }
        }
        return walls >= 3;
    }

    /** The inside of a building nobody has made a base of, within 20 blocks (a village house, a ruin...). */
    @Nullable
    private BlockPos strayBuilding(Bases bases) {
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos q : BlockPos.betweenClosed(feet.offset(-20, -4, -20), feet.offset(20, 4, 20))) {
            double d = q.distSqr(feet);
            if (d >= bestD || !indoors(level, q)) {
                continue;
            }
            BlockPos p = q.immutable();
            boolean bad = false;
            for (BlockPos b : badBuildings) {
                bad |= b.distManhattan(p) <= 8;
            }
            if (bad || bases.nearest(level.dimension(), Vec3.atCenterOf(p), 24) != null) {
                continue;
            }
            best = p;
            bestD = d;
        }
        return best;
    }

    /** A spot for the chest inside: against a wall, next to where we stand. */
    @Nullable
    private BlockPos chestSpotInside(BlockPos home) {
        ServerLevel level = self.serverLevel();
        BlockPos fallback = null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos c = home.relative(d);
            if (!level.getBlockState(c).canBeReplaced() || !level.getBlockState(c.above()).canBeReplaced()
                    || level.getBlockState(c.below()).getCollisionShape(level, c.below()).isEmpty() || !indoors(level, c)
                    || self.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(c))) {
                continue;
            }
            if (!level.getBlockState(c.relative(d)).getCollisionShape(level, c.relative(d)).isEmpty()) {
                return c;
            }
            fallback = c;
        }
        return fallback;
    }

    @Nullable
    private BlockPos strayStashSpot() {
        BlockPos feet = self.blockPosition();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = feet.relative(d);
            if (self.level().getBlockState(p).canBeReplaced() && self.level().getBlockState(p.above()).canBeReplaced()
                    && !self.level().getBlockState(p.below()).getCollisionShape(self.level(), p.below()).isEmpty() && !Motor.atPortal(self.level(), p)) {
                return p;
            }
        }
        return null;
    }

    // ================================================================== chest UI

    /** Walk to a chest, open it like a player (right click), run {@code work} on the open screen, close it. */
    private Status visit(BlockPos pos, java.util.function.Consumer<AbstractContainerMenu> work) {
        ServerLevel level = self.serverLevel();
        if (!WorkReservations.claim(level, pos, self.getUUID(), level.getGameTime())) return Status.DONE;
        if (level.getBlockEntity(pos) == null) {
            perception.forgetBlock(pos);
            return Status.FAILED;
        }
        if (self.containerMenu != self.inventoryMenu) {
            AbstractContainerMenu menu = self.containerMenu;
            work.accept(menu);
            Container container = menuContainer(menu);
            if (container != null && Bases.get(self.getServer()).isBaseChest(level.dimension(), pos)) {
                Bases.get(self.getServer()).record(level.dimension(), pos, container);
            }
            self.closeContainer();
            WorkReservations.release(level, self.getUUID());
            return Status.DONE;
        }
        Vec3 center = Vec3.atCenterOf(pos);
        if (self.getEyePosition().distanceTo(center) > Motor.BLOCK_REACH - 0.5) {
            motor.navigate(center, 2.0, false);
            return motor.stuckCount() > 6 ? Status.FAILED : Status.WORKING;
        }
        motor.stop();
        motor.lookAt(center);
        Direction face = Direction.getNearest(self.getX() - center.x, self.getEyeY() - center.y, self.getZ() - center.z);
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        self.gameMode.useItemOn(self, level, self.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
        self.swing(InteractionHand.MAIN_HAND);
        if (self.containerMenu == self.inventoryMenu && ++openTries > 60) {
            return Status.FAILED; // blocked (solid block / cat on top...)
        }
        return Status.WORKING;
    }

    private List<Slot> containerSlots(AbstractContainerMenu menu) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : menu.slots) {
            if (s.container != self.getInventory()) {
                out.add(s);
            }
        }
        return out;
    }

    @Nullable
    private Container menuContainer(AbstractContainerMenu menu) {
        for (Slot s : menu.slots) {
            if (s.container != self.getInventory()) {
                return s.container;
            }
        }
        return null;
    }

    private void shiftClickInventorySlot(AbstractContainerMenu menu, int inventoryIndex) {
        for (Slot slot : menu.slots) {
            if (slot.container == self.getInventory() && slot.getContainerSlot() == inventoryIndex) {
                menu.clicked(slot.index, 0, ClickType.QUICK_MOVE, self);
                return;
            }
        }
    }

    private int count(Item item) {
        return self.getInventory().countItem(item);
    }

    private int slotOf(Item item) {
        Inventory inv = self.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    // ================================================================== chat reports

    private Map<Item, Integer> snapshot() {
        Map<Item, Integer> m = new HashMap<>();
        for (ItemStack s : self.getInventory().items) {
            if (!s.isEmpty()) {
                m.merge(s.getItem(), s.getCount(), Integer::sum);
            }
        }
        return m;
    }

    /** Items present in {@code a} but not (or fewer) in {@code b}. */
    private static Map<Item, Integer> diff(Map<Item, Integer> a, Map<Item, Integer> b) {
        Object2IntLinkedOpenHashMap<Item> out = new Object2IntLinkedOpenHashMap<>();
        a.forEach((item, n) -> {
            int d = n - b.getOrDefault(item, 0);
            if (d > 0) {
                out.put(item, d);
            }
        });
        return out;
    }

    private void report(String verb, String key, BlockPos pos, Map<Item, Integer> items) {
        MutableComponent list = Component.empty();
        StringBuilder plain = new StringBuilder(verb).append(' ').append(pos.getX()).append(' ').append(pos.getY()).append(' ').append(pos.getZ());
        int shown = 0;
        for (Map.Entry<Item, Integer> e : items.entrySet()) {
            if (shown > 0) {
                list.append(", ");
            }
            if (shown++ >= 8) {
                list.append("…");
                break;
            }
            list.append(new ItemStack(e.getKey()).getHoverName()).append("×" + e.getValue());
        }
        boolean first = true;
        for (Map.Entry<Item, Integer> e : items.entrySet()) {
            plain.append(first ? ' ' : ',').append(ForgeRegistries.ITEMS.getKey(e.getKey())).append('=').append(e.getValue());
            first = false;
        }
        Chat.say(self, Component.translatable(key, pos.getX(), pos.getY(), pos.getZ(), list), plain.toString());
    }
}
