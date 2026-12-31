package com.rlclones.ai;

import com.rlclones.Config;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Crafting and smelting through the same UI a player uses: the 2x2 grid of the inventory screen, a crafting table
 * screen and a furnace screen. Items are placed with the recipe book (exactly what clicking a recipe does) and
 * results / furnace inputs are moved with shift-clicks. Tables and furnaces are placed like any block.
 */
public final class Crafting {
    public enum Status {WORKING, DONE}

    private static final Item[] SWORDS = {Items.DIAMOND_SWORD, Items.IRON_SWORD, Items.STONE_SWORD, Items.WOODEN_SWORD};
    private static final Item[] PICKAXES = {Items.DIAMOND_PICKAXE, Items.IRON_PICKAXE, Items.STONE_PICKAXE, Items.WOODEN_PICKAXE};
    private static final Item[] AXES = {Items.DIAMOND_AXE, Items.IRON_AXE, Items.STONE_AXE, Items.WOODEN_AXE};
    private static final Item[] SHOVELS = {Items.DIAMOND_SHOVEL, Items.IRON_SHOVEL, Items.STONE_SHOVEL, Items.WOODEN_SHOVEL};
    private static final Item[] ARMOR = {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS,
            Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};

    private final ServerPlayer self;
    private final Motor motor;
    private final Perception perception;

    private int stage;
    private int timer;
    private int actions;
    @Nullable
    private CraftingRecipe recipe;
    @Nullable
    private BlockPos station;
    private boolean smelting;

    // a furnace we loaded and will come back to
    @Nullable
    private BlockPos furnace;
    private long furnaceReadyAt;
    /** What the furnace is cooking: more of the same is added while passing by instead of waiting for the batch to end. */
    @Nullable
    private Item furnaceItem;
    private long topUpAt;

    public int crafted;
    public int smelted;
    /** Something a higher-level task needs right now (a chest for the base, a hoe for the field...); crafted first. */
    @Nullable
    public Item forcedTarget;
    /** Where the last thing that needed a crafting table was made (diagnostics, tests). */
    @Nullable
    public BlockPos lastTable;
    /** When a better pickaxe last made crafting urgent (once in 400 ticks: no loop if it cannot be made after all). */
    private long upgradeAt = Long.MIN_VALUE / 2;
    private long toolUpgradeAt = Long.MIN_VALUE / 2;
    /** When smelting (or taking out what was smelted) last made crafting urgent. */
    private long smeltUrgentAt = Long.MIN_VALUE / 2;
    /** What a recipe makes -> game time until which it is left alone (it could not be carried out here: no room for a table...). */
    private final Map<Item, Long> blockedUntil = new HashMap<>();
    /** Until when no furnace / brewing stand is put down or used (it could not be put down). */
    private long stationBlockedUntil = Long.MIN_VALUE / 2;
    public int giveUps;
    public String placeDebug = "";

    public Crafting(ServerPlayer self, Motor motor, Perception perception) {
        this.self = self;
        this.motor = motor;
        this.perception = perception;
    }

    // ================================================================== planning

    /** Is there anything worth doing at a crafting table / furnace right now? */
    private long workTick = Long.MIN_VALUE;
    private int workInv = -1;
    private long workSeen = Long.MIN_VALUE;
    private boolean workCached;
    private long workRecipeGeneration = -1;
    @Nullable
    private Item workForced;

    /** For the onlookers: an answer up to {@code old} ticks old will do. */
    public boolean hasWork(int old) {
        long age = self.level().getGameTime() - workTick;
        return age >= 0 && age < old ? workCached : hasWork();
    }

    public boolean hasWork() {
        // asked by this clone and by each clone watching it: worked out again if the bag changed, or half a second later (a table come in sight, a furnace done)
        long now = self.level().getGameTime();
        int inv = self.getInventory().getTimesChanged();
        long age = now - workTick;
        if (age >= 0 && (age == 0 ? perception.lastUpdate() == workSeen : age < 10 && !workCached) && inv == workInv && forcedTarget == workForced && workRecipeGeneration == recipeGeneration) {
            return workCached;
        }
        workCached = plan(self) != null || smeltWork() || furnaceReady() || stationToPlace() != null || doneFurnace() != null;
        workRecipeGeneration = recipeGeneration;
        workForced = forcedTarget;
        workTick = now;
        workInv = inv;
        workSeen = perception.lastUpdate();
        return workCached;
    }

    /** A furnace / brewing stand in the bag and none around: put it down so it can be used. */
    @Nullable
    private Item stationToPlace() {
        if (!self.onGround() || self.isInWater() || self.level().getGameTime() < stationBlockedUntil || noRoomHere()) {
            return null;
        }
        if (count(self, Items.FURNACE) > 0 && nearest(Perception.BlockKind.FURNACE, 24) == null) {
            return Items.FURNACE;
        }
        if (count(self, Items.BREWING_STAND) > 0 && nearest(Perception.BlockKind.BREWING, 24) == null) {
            return Items.BREWING_STAND;
        }
        return null;
    }

    private boolean placeOnly;
    @Nullable
    private Item placeItem;

    private static int cobble(Player p) {
        return countTag(p, ItemTags.STONE_CRAFTING_MATERIALS);
    }

    private static boolean hasItem(Player p, Item item) {
        return count(p, item) > 0;
    }

    /** A blaze rod for brewing: not one of the seven that are to be eyes of ender (R-56). */
    private static boolean rodToSpare(Player p) {
        int rods = count(p, Items.BLAZE_ROD);
        return rods > 8 || rods > 0 && rods <= 2 && !(p instanceof com.rlclones.clone.ClonePlayer c && c.controller().endgame().underWay());
    }

    private static boolean brewingStandNearby(Player p) {
        return p instanceof com.rlclones.clone.ClonePlayer c
                && Senses.nearestBlock(c.controller().perception(), p, Perception.BlockKind.BREWING, 24) != null;
    }

    /** How much more cobblestone the clone needs for stone tools, a furnace and a brewing stand (0 = enough). */
    public static int stoneNeeded(Player p) {
        if (tierOf(p, PickaxeItem.class) < 0) {
            return 0; // cannot mine stone yet
        }
        int need = 0;
        if (tierOf(p, PickaxeItem.class) < 1) {
            need += 3;
        }
        if (bestWeapon(p) < Equipment.attackDamage(new ItemStack(Items.STONE_SWORD)) - 0.01) {
            need += 2;
        }
        if (tierOf(p, AxeItem.class) < 1) {
            need += 3;
        }
        if (count(p, Items.FURNACE) == 0 && (!furnaceNearby(p) || furnaceShort(p))) {
            need += 8;
        }
        if (rodToSpare(p) && !hasItem(p, Items.BREWING_STAND) && !brewingStandNearby(p)) {
            need += 3;
        }
        return Math.max(0, need - cobble(p));
    }

    /** The furnace we left a batch in is far away now: not worth the walk (and not a reason to never smelt again). */
    private boolean furnaceFar() {
        return furnace != null && self.blockPosition().distSqr(furnace) > 40 * 40;
    }

    /** A smelt is waiting on us (ore and fuel and a furnace to hand, or a batch ready to take): long jobs break off for it (same pacing as {@link #urgent}). */
    public boolean smeltDue() {
        return self.level().getGameTime() - smeltUrgentAt >= 400 && (furnaceReady() && worthStopping(new ItemStack(furnaceItem))
                || smeltWork() && smeltables(self).stream().anyMatch(i -> worthStopping(self.getInventory().items.get(i))));
    }

    /** Not for copper, charcoal or meat with food in the bag: those wait until the dig is over (soak: a third of all digs were broken off after 200 ticks, mostly for copper). */
    private boolean worthStopping(ItemStack raw) {
        return !raw.is(ItemTags.LOGS) && !raw.is(ItemTags.COPPER_ORES) && !raw.is(Tags.Items.RAW_MATERIALS_COPPER) && !(raw.isEdible() && FoodAid.foodItems(self) >= 2);
    }

    /** The furnace a batch was left in is gone (broken, burnt away): forgotten, or it would stop every later smelting and the one in the bag from being put down. */
    private void validateFurnace() {
        if (furnace != null && self.level().isLoaded(furnace) && !(self.level().getBlockState(furnace).getBlock() instanceof net.minecraft.world.level.block.AbstractFurnaceBlock)) {
            furnace = null;
        }
    }

    /** A furnace within reach of what we have seen with finished goods in its output (ours or anybody's, whatever we remember of it): the nearest, or null. */
    @Nullable
    public BlockPos doneFurnace() {
        BlockPos best = null;
        double bestD = 30 * 30;
        for (var e : perception.blocks().entrySet()) {
            if (e.getValue() != Perception.BlockKind.FURNACE) {
                continue;
            }
            double d = e.getKey().distSqr(self.blockPosition());
            if (d < bestD && reachable(e.getKey()) && self.level().getBlockEntity(e.getKey()) instanceof AbstractFurnaceBlockEntity f && !f.getItem(2).isEmpty()) {
                bestD = d;
                best = e.getKey().immutable();
            }
        }
        return best;
    }

    /** The furnace we know of is cooking a batch of something (a bag of other raw food / ore waits behind it). */
    public boolean furnaceBusy() {
        validateFurnace();
        return furnace != null && !furnaceFar() && self.level().getGameTime() < furnaceReadyAt;
    }

    private static boolean busyNear(Player p) {
        return p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && c.controller().crafting().furnaceBusy();
    }

    /** Four or more raw things to cook, the furnace round here taken up and none to put down: a second one is wanted (the cobblestone for it first). */
    public static boolean furnaceShort(Player p) {
        return count(p, Items.FURNACE) == 0 && busyNear(p) && smeltables(p).size() >= 1 && rawCount(p) >= 4;
    }

    private static int rawCount(Player p) {
        int n = 0;
        for (int i : smeltables(p)) {
            n += p.getInventory().items.get(i).getCount();
        }
        return n;
    }

    @Nullable
    private BlockPos ownFurnace;

    private boolean furnaceReady() {
        validateFurnace();
        return furnace != null && !furnaceFar() && self.level().getGameTime() >= furnaceReadyAt;
    }

    private int crowdedMisses;

    /** Three or more other clones within 8 blocks: a walk that does not arrive is the crowd's doing (twice at most), and no reason for yet another table. */
    private boolean crowded() {
        int n = 0;
        for (Player p : self.level().players()) {
            if (p != self && p.distanceToSqr(self) < 64) {
                n++;
            }
        }
        return n >= 3;
    }

    private boolean reachable(@javax.annotation.Nullable BlockPos p) {
        return p != null && !badStations.contains(p, self.level().getGameTime());
    }

    /** Stations no walk got to (soak: half an hour of walking at the same table on another level). */
    private final com.rlclones.ai.util.Avoided badStations = new com.rlclones.ai.util.Avoided();

    private void avoidStation(BlockPos p) {
        badStations.add(p, self.level().getGameTime());
        perception.forgetBlock(p);
    }

    private BlockPos noRoomAt;
    private long noRoomUntil;

    /** There was nowhere to put a table / furnace down right here a while ago: none is planned with until we are somewhere else (soak: a recipe a minute tried for half an hour in one hole). */
    private boolean noRoomHere() {
        return noRoomAt != null && self.level().getGameTime() < noRoomUntil && noRoomAt.closerThan(self.blockPosition(), 6);
    }

    private BlockPos nearest(Perception.BlockKind kind, double radius) {
        return Senses.nearestBlock(perception, self, kind, radius, this::reachable);
    }

    private static int count(Player p, Item item) {
        return p.getInventory().countItem(item);
    }

    private static int countTag(Player p, net.minecraft.tags.TagKey<Item> tag) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) {
            if (s.is(tag)) {
                n += s.getCount();
            }
        }
        return n;
    }

    private static int tierOf(Player p, Class<?> type) {
        int best = -1;
        for (ItemStack s : p.getInventory().items) {
            if (type.isInstance(s.getItem()) && s.getItem() instanceof TieredItem t) {
                best = Math.max(best, t.getTier().getLevel());
            }
        }
        return best;
    }

    static boolean hasGoldenBoots(Player p) {
        return p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).is(Items.GOLDEN_BOOTS) || hasItem(p, Items.GOLDEN_BOOTS);
    }

    private static boolean hasShield(Player p) {
        if (p.getOffhandItem().getItem() instanceof ShieldItem) {
            return true;
        }
        for (ItemStack s : p.getInventory().items) {
            if (s.getItem() instanceof ShieldItem) {
                return true;
            }
        }
        return false;
    }

    private static double bestWeapon(Player p) {
        double best = Equipment.attackDamage(p.getMainHandItem());
        for (ItemStack s : p.getInventory().items) {
            if (s.getItem() instanceof SwordItem || s.getItem() instanceof AxeItem) {
                best = Math.max(best, Equipment.attackDamage(s));
            }
        }
        return best;
    }

    private static boolean armorUpgrade(Player p, ArmorItem target) {
        return armorImproves(p, new ItemStack(target));
    }

    /** One inventory pass for the eight standard armor candidates. Rebuilt on every call. */
    public static void addArmorUpgrades(Player p, List<Item> out) {
        var best = new java.util.EnumMap<net.minecraft.world.entity.EquipmentSlot, Double>(
                net.minecraft.world.entity.EquipmentSlot.class);
        for (Item it : ARMOR) {
            var slot = ((ArmorItem) it).getEquipmentSlot();
            best.computeIfAbsent(slot, k -> Equipment.armorScore(p.getItemBySlot(k)));
        }
        for (ItemStack stack : p.getInventory().items) {
            if (stack.getItem() instanceof ArmorItem armor && best.containsKey(armor.getEquipmentSlot())) {
                var slot = armor.getEquipmentSlot();
                best.put(slot, Math.max(best.get(slot), Equipment.armorScore(stack)));
            }
        }
        for (Item it : ARMOR) {
            if (Equipment.armorScore(new ItemStack(it)) > best.get(((ArmorItem) it).getEquipmentSlot()) + 0.01) {
                out.add(it);
            }
        }
    }

    public static boolean armorImproves(Player p, ItemStack target) {
        if (!(target.getItem() instanceof ArmorItem armor)) return false;
        var slot = armor.getEquipmentSlot();
        double best = Equipment.armorScore(p.getItemBySlot(slot));
        for (ItemStack stack : p.getInventory().items)
            if (stack.getItem() instanceof ArmorItem other && other.getEquipmentSlot() == slot)
                best = Math.max(best, Equipment.armorScore(stack));
        return Equipment.armorScore(target) > best + 0.01;
    }

    /** Items that would improve the clone, most important first. */
    private static final Item[] BOATS = {Items.OAK_BOAT, Items.SPRUCE_BOAT, Items.BIRCH_BOAT, Items.JUNGLE_BOAT, Items.ACACIA_BOAT,
            Items.DARK_OAK_BOAT, Items.MANGROVE_BOAT, Items.CHERRY_BOAT, Items.BAMBOO_RAFT};

    /** A forced pickaxe the player has (or better) by now is not wanted again. */
    private static boolean satisfied(Player p, @Nullable Item forced) {
        return forced == Items.SHIELD && hasShield(p) || forced == Items.BUCKET && hasBucket(p) || forced == Items.FLINT_AND_STEEL && hasItem(p, forced)
                || forced instanceof ArmorItem a && (p.getItemBySlot(a.getEquipmentSlot()).is(a) || hasItem(p, a))
                || forced instanceof PickaxeItem fp && tierOf(p, PickaxeItem.class) >= ((TieredItem) fp).getTier().getLevel()
                && !(fp == Items.STONE_PICKAXE && Equipment.wantsStonePickaxe(p)) /* (a spare one) */;
    }

    private static int countFresh(Player p, Item item) {
        int n = 0;
        for (ItemStack st : p.getInventory().items) {
            if (st.is(item) && !Equipment.worn(st)) {
                n += st.getCount();
            }
        }
        return n;
    }

    /** The best pickaxe / axe / sword in the bag is worn out (a sixth left): one of the same material is wanted again (the worn one stays as the spare). */
    private static final Item[][] REPLACEMENT_KINDS={PICKAXES,AXES,SWORDS};
    private static final Map<Item,Integer> REPLACEMENT_BITS=makeReplacementBits();
    private static Map<Item,Integer> makeReplacementBits(){
        Map<Item,Integer> bits=new java.util.IdentityHashMap<>();
        int index=0;
        for(Item[] kind:REPLACEMENT_KINDS)for(Item item:kind)bits.put(item,1<<index++);
        return java.util.Collections.unmodifiableMap(bits);
    }

    /** One live inventory scan. No tick cache, so direct ItemStack damage changes are seen immediately. */
    public static void addWornReplacements(Player p,List<Item> out){
        int have=0,sound=0;
        for(ItemStack stack:p.getInventory().items){
            Integer bit=REPLACEMENT_BITS.get(stack.getItem());
            if(bit==null||!stack.is(stack.getItem()))continue;
            have|=bit;
            if(!Equipment.worn(stack))sound|=bit;
        }
        int index=0;
        for(Item[] kind:REPLACEMENT_KINDS){
            int mask=((1<<kind.length)-1)<<index;
            int best=Integer.lowestOneBit(have&mask);
            if(best!=0&&(sound&best)==0)out.add(0,kind[Integer.numberOfTrailingZeros(best)-index]);
            index+=kind.length;
        }
    }

    private static Object modOwner;
    private static List<Entry> modGear = List.of();
    private static List<Entry> freeGear = List.of();

    private static java.util.Map<Item, List<Entry>> modGearByIngredient = java.util.Map.of();

    /** Recipe-driven equipment of any namespace; rebuilt after recipe reload. */
    private static void ensureModGear(ServerPlayer sp) {
        var manager = sp.serverLevel().getRecipeManager();
        if (modOwner == manager) {
            return;
        }
        List<Entry> list = new ArrayList<>();
        for (Entry e : index(sp)) {
            Item it = e.result().getItem();
            // Recipes can be supplied by mods/datapacks even when their output uses a vanilla item ID.
            if (it instanceof ArmorItem || it instanceof SwordItem || it instanceof TieredItem) {
                list.add(e);
            }
        }
        java.util.Map<Item, List<Entry>> byIngredient = new java.util.HashMap<>();
        List<Entry> free = new ArrayList<>();
        for (Entry e : list) {
            if (e.recipe().getIngredients().stream().allMatch(ing -> ing.isEmpty())) free.add(e);
            for (var ing : e.recipe().getIngredients()) {
                for (ItemStack st : ing.getItems()) {
                    var es = byIngredient.computeIfAbsent(st.getItem(), k -> new ArrayList<>());
                    if (!es.contains(e)) {
                        es.add(e);
                    }
                }
            }
        }
        modGear = list;
        freeGear = free;
        modGearByIngredient = byIngredient;
        modOwner = manager;
    }

    /** The mod gear would beat what is worn / held (armour by defence in its slot, a sword by damage, a tool by tier). */
    private static boolean modBetter(Player p, ItemStack result) {
        Item it = result.getItem();
        boolean better;
        if (it instanceof net.minecraft.world.item.ArmorItem a) {
            better = armorImproves(p, result);
        } else if (it instanceof SwordItem) {
            better = Equipment.attackDamage(result) > bestWeapon(p) + 0.01;
        } else if (it instanceof PickaxeItem || it instanceof AxeItem || it instanceof net.minecraft.world.item.ShovelItem || it instanceof HoeItem) {
            int have = it instanceof PickaxeItem ? tierOf(p, PickaxeItem.class) : it instanceof AxeItem ? tierOf(p, AxeItem.class)
                    : it instanceof HoeItem ? tierOf(p, HoeItem.class) : tierOf(p, net.minecraft.world.item.ShovelItem.class);
            better = ((TieredItem) it).getTier().getLevel() > have;
        } else {
            better = false;
        }
        return better;
    }

    /**
     * An ingredient of some other mod's armour / weapon / tool that would beat what this clone has (copper ingots for a copper set...): kept in the
     * bag and fetched from the chest, not put away as a surplus - the gear needs a bagful of it before it can be made.
     */
    public static boolean modGearMaterial(Player p, ItemStack s) { return gearMaterial(p, s, false); }
    public static boolean armorMaterial(Player p, ItemStack s) { return gearMaterial(p, s, true); }
    private static boolean gearMaterial(Player p, ItemStack s, boolean armorOnly) {
        if (!(p instanceof ServerPlayer sp) || s.isEmpty()) {
            return false;
        }
        ensureModGear(sp);
        var es = modGearByIngredient.get(s.getItem());
        if (es == null) {
            return false;
        }
        for (Entry e : es) {
            if (armorOnly && !(e.result().getItem() instanceof ArmorItem)) continue;
            if (modBetter(p, e.result())) {
                return true;
            }
        }
        return false;
    }

    private static java.util.Set<Entry> gearCandidates(ServerPlayer p) {
        ensureModGear(p);
        java.util.Set<Entry> candidates = new java.util.LinkedHashSet<>(freeGear);
        for (ItemStack stack : p.getInventory().items) {
            var uses = modGearByIngredient.get(stack.getItem());
            if (!stack.isEmpty() && uses != null) candidates.addAll(uses);
        }
        return candidates;
    }

    private static boolean craftableArmor(ServerPlayer p) {
        for (Entry e : gearCandidates(p))
            if (e.result().getItem() instanceof ArmorItem && armorImproves(p, e.result()) && canCraft(p, e.recipe())) return true;
        return false;
    }

    /** Armour / weapons / tools of other mods that the bag holds the materials for and that beat what we wear / hold: made as well (their recipes are read, not named here). */
    private static void addModGear(Player p, List<Item> out) {
        if (!(p instanceof ServerPlayer sp)) {
            return;
        }
        ensureModGear(sp);
        java.util.Set<Entry> candidates = gearCandidates(sp);
        List<Entry> available = new ArrayList<>();
        for (Entry e : candidates) {
            if (modBetter(p, e.result()) && canCraft(p, e.recipe())) available.add(e);
        }
        available.sort(java.util.Comparator.<Entry>comparingDouble(e -> Equipment.armorScore(e.result())).reversed()
                .thenComparing(e -> e.recipe().getId().toString()));
        java.util.Set<Item> added = new java.util.HashSet<>();
        Item forced = p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null ? c.controller().crafting().forcedTarget : null;
        int priority = forced != null && !out.isEmpty() && out.get(0) == forced ? 1 : 0;
        for (Entry e : available) {
            Item item = e.result().getItem();
            if (!added.add(item) || item == forced && out.contains(item)) continue;
            if (item instanceof ArmorItem) {
                // Complete a useful armor set before discretionary tools/cosmetics.
                out.remove(item);
                out.add(priority++, item);
            } else if (!out.contains(item)) out.add(item);
        }
    }

    public static boolean deferEarlyTool(Player player,Item item) {
        if(item!=Items.WOODEN_HOE&&item!=Items.STONE_HOE&&item!=Items.WOODEN_SHOVEL&&item!=Items.STONE_SHOVEL)return false;
        for(var slot:new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,net.minecraft.world.entity.EquipmentSlot.FEET})
            if(!(player.getItemBySlot(slot).getItem() instanceof ArmorItem armor)||armor.getMaterial()!=net.minecraft.world.item.ArmorMaterials.NETHERITE)return true;
        return false;
    }

    private static List<Item> wanted(Player p) {
        List<Item> out = new ArrayList<>();
        if (!com.rlclones.clone.CloneMobs.canUseHands(p)) {
            return out; // a clone mob with no hands crafts nothing
        }
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && c.controller().crafting().forcedTarget != null
                && !satisfied(p, c.controller().crafting().forcedTarget)) {
            out.add(c.controller().crafting().forcedTarget);
        }
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && (c.controller().swamALot() || Boating.onIce(p)) && Boating.boatSlot(p) < 0) {
            out.addAll(List.of(BOATS)); // lots of swimming lately: a boat would help
        }
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && c.controller().swamALot()
                && countTag(p, ItemTags.PLANKS) >= 6 && countTag(p, ItemTags.WOODEN_DOORS) == 0) {
            out.add(Items.OAK_DOOR); // R-23: somewhere to breathe under water
        }
        if (tierOf(p, HoeItem.class) < 0 && (Farming.seedSlot(p) >= 0 || tierOf(p, PickaxeItem.class) >= 0)) {
            // a field feeds us for good: the hoe comes right after the first pickaxe, before weapons and other tools
            if(tierOf(p,PickaxeItem.class)>=Tiers.IRON.getLevel())out.add(Items.IRON_HOE);
            out.add(Items.STONE_HOE);
            out.add(Items.WOODEN_HOE);
        }
        double weapon = bestWeapon(p);
        for (Item sword : SWORDS) {
            if (Equipment.attackDamage(new ItemStack(sword)) > weapon + 0.01) {
                out.add(sword);
            }
        }
        if (!hasShield(p)) {
            out.add(Items.SHIELD);
        }
        if (count(p, Items.GOLD_INGOT) >= 4 && tierOf(p, PickaxeItem.class) >= 2 && !hasGoldenBoots(p)) {
            out.add(Items.GOLDEN_BOOTS); // for the Nether: piglins leave alone who wears gold
        }
        int pick = tierOf(p, PickaxeItem.class);
        for (Item it : PICKAXES) {
            if (((TieredItem) it).getTier().getLevel() > pick) {
                out.add(it);
            }
        }
        int axe = tierOf(p, AxeItem.class);
        for (Item it : AXES) {
            if (((TieredItem) it).getTier().getLevel() > axe) {
                out.add(it);
            }
        }
        int shovel = tierOf(p, net.minecraft.world.item.ShovelItem.class);
        for (Item it : SHOVELS) {
            if (((TieredItem) it).getTier().getLevel() > shovel && ((TieredItem) it).getTier().getLevel() <= Math.max(pick, 0) + 1
                    && countTag(p, ItemTags.PLANKS) + countTag(p, ItemTags.LOGS) * 4 >= 12) { // (only from spare wood: the pen's gate, the table... come first)
                out.add(it); // dirt, sand and gravel go fast with it (stairs and shafts dig a lot of them); never a better one than the pickaxe
            }
        }
        addArmorUpgrades(p, out);

        if (rodToSpare(p) && !hasItem(p, Items.BREWING_STAND) && !brewingStandNearby(p)) {
            out.add(Items.BREWING_STAND);
        }
        if (rodToSpare(p) && !hasItem(p, Items.BLAZE_POWDER) && (hasItem(p, Items.BREWING_STAND) || brewingStandNearby(p))) {
            out.add(Items.BLAZE_POWDER);
        }
        if (count(p, Items.GLASS) >= 3 && !hasItem(p, Items.GLASS_BOTTLE) && (hasItem(p, Items.BREWING_STAND) || brewingStandNearby(p))) {
            out.add(Items.GLASS_BOTTLE);
        }
        int sticksAndPlanks = count(p, Items.STICK) + countTag(p, ItemTags.PLANKS) * 2 + countTag(p, ItemTags.LOGS) * 8;
        boolean launcher = false;
        for (ItemStack s : p.getInventory().items) {
            launcher |= Equipment.isLauncher(s);
        }
        if (!launcher && count(p, Items.STRING) >= 3 && sticksAndPlanks >= 3) {
            out.add(Items.BOW);
        }
        if (launcher && count(p, Items.ARROW) < 16 && hasItem(p, Items.FLINT) && hasItem(p, Items.FEATHER) && sticksAndPlanks >= 1) {
            out.add(Items.ARROW);
        }
        if (Fishing.rodSlot(p) < 0 && count(p, Items.STRING) >= (launcher ? 2 : 5) /* (three of them are for the bow) */ && sticksAndPlanks >= 3) {
            out.add(Items.FISHING_ROD);
        }
        if (count(p, Items.WHEAT) >= 3 && FoodAid.foodItems(p) < 12) {
            out.add(Items.BREAD); // wheat from a field or a hay bale: bread
        }
        if (count(p, Items.CAMPFIRE) == 0 && Campfire.hasRaw(p) && count(p, Items.COAL) + count(p, Items.CHARCOAL) >= 1 && countTag(p, ItemTags.LOGS) >= 3
                && sticksAndPlanks >= 3 && !(p instanceof com.rlclones.clone.ClonePlayer cc && cc.controller() != null && cc.controller().campfire().existing() != null)) {
            out.add(Items.CAMPFIRE); // raw food and nothing to cook it on: a campfire burns no fuel
        }
        if (count(p, Items.GUNPOWDER) >= 5 && countTag(p, ItemTags.SAND) >= 4) {
            out.add(Items.TNT);
        }
        if (count(p, Items.TORCH) < 16 && count(p, Items.COAL) + count(p, Items.CHARCOAL) >= (hasItem(p, Items.TORCH) ? 2 : 1) && sticksAndPlanks >= 1) {
            out.add(Items.TORCH); // light for caves and around the base
        }
        if (!hasItem(p, Items.FLINT_AND_STEEL) && hasItem(p, Items.IRON_INGOT) && hasItem(p, Items.FLINT) && count(p, Items.OBSIDIAN) >= 10) {
            out.add(Items.FLINT_AND_STEEL); // to light the portal frame
        }
        // a base with no furnace by it: one for the house (cobblestone to spare; it is put down by the clone like any station)
        if (p instanceof com.rlclones.clone.ClonePlayer hc && count(p, Items.FURNACE) == 0 && cobble(p) >= furnaceStone(p) && !furnaceNearby(p)
                && com.rlclones.clone.Bases.get(hc.getServer()).nearest(hc.level().dimension(), hc.position(), 12) != null) {
            out.add(Items.FURNACE);
        }
        if (count(p, Items.IRON_INGOT) >= 3 && !hasBucket(p)) {
            // (an iron pickaxe that can be made now comes first: the first three ingots were going into the bucket, and diamonds wait for the pickaxe)
            if (firstBucketWanted(p) && (pick >= 2 || !makeable(p, Items.IRON_PICKAXE))) {
                out.add(0, Items.BUCKET); // never had one: the bucket first (water for a field, putting out fire...)
            } else {
                out.add(Items.BUCKET);
            }
        }
        // Advanced progression: use the ordinary recipe book and ingredients, not item spawning.
        if (pick >= Tiers.DIAMOND.getLevel() && count(p, Items.ENCHANTING_TABLE) == 0
                && count(p, Items.DIAMOND) >= 2 && count(p, Items.OBSIDIAN) >= 4 && hasItem(p, Items.BOOK)) {
            out.add(Items.ENCHANTING_TABLE);
        }
        addWornReplacements(p, out);
        addModGear(p, out);
        if (pick < Tiers.IRON.getLevel()) {
            // soak: ingots arrive one by one and an iron sword / iron armour took them before the third: nothing of iron but the pickaxe until it is made
            // (and the shield, for the very first: of 64 wounded clones a skeleton shot 11 without one, 1 with it)
            out.removeIf(it -> it instanceof TieredItem t && !(it instanceof PickaxeItem) && t.getTier() == Tiers.IRON
                    || it instanceof ArmorItem a && a.getMaterial() == net.minecraft.world.item.ArmorMaterials.IRON);
        }
        if (pick < Tiers.DIAMOND.getLevel()) {
            // the same with diamonds (soak: four into boots, two into a sword, twice, and none of the sixteen had what digs obsidian)
            out.removeIf(it -> it instanceof TieredItem t && !(it instanceof PickaxeItem) && t.getTier() == Tiers.DIAMOND
                    || it instanceof ArmorItem a && a.getMaterial() == net.minecraft.world.item.ArmorMaterials.DIAMOND);
        }
        if (cobble(p) < 12 && Equipment.wantsStonePickaxe(p)) {
            out.removeIf(it -> it instanceof TieredItem t && t.getTier() == Tiers.STONE && !(it instanceof PickaxeItem)); // (the third pickaxe's stone went into an axe)
        }
        if (Progression.ironNeed(p) > 0) {
            // soak: of sixteen with nothing on, hoes, shovels and axes of iron for one suit of armour; those of stone do
            out.removeIf(it -> it instanceof TieredItem t && t.getTier() == Tiers.IRON && !(it instanceof PickaxeItem) && !(it instanceof SwordItem));
        }
        out.removeIf(it -> it instanceof TieredItem && !(it instanceof PickaxeItem) && countFresh(p, it) >= 1 || it instanceof PickaxeItem && countFresh(p, it) >= 2); // (one of a tool is enough: a bag full of wooden hoes is no help)
        out.removeIf(item->deferEarlyTool(p,item));
        return out;
    }

    private static final java.util.Set<Item> PRECIOUS = java.util.Set.of(Items.DIAMOND, Items.EMERALD, Items.NETHERITE_INGOT, Items.NETHER_STAR,
            Items.TOTEM_OF_UNDYING, Items.ENDER_PEARL, Items.BLAZE_ROD, Items.ELYTRA, Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK);
    private long curiosityAt = -1000;
    @Nullable
    private CraftingRecipe curiosityRecipe;

    /** A craftable recipe whose result this clone has never had (refreshed every 5 s; skips precious ingredients). */
    @Nullable
    CraftingRecipe curiosity(boolean tableAccess) {
        long now = self.level().getGameTime();
        if (now - curiosityAt < 100) {
            return curiosityRecipe != null && canCraft(self, curiosityRecipe) && (tableAccess || curiosityRecipe.canCraftInDimensions(2, 2))
                    && !knows(curiosityRecipe) && !deferEarlyTool(self,curiosityRecipe.getResultItem(self.level().registryAccess()).getItem()) ? curiosityRecipe : null;
        }
        curiosityAt = curiosityAt < 0 ? now - self.getRandom().nextInt(100) : now; // (each at a time of its own: see Achievements.hasGoal)
        curiosityRecipe = null;
        com.rlclones.ai.brain.Brain b = ((com.rlclones.clone.ClonePlayer) self).getCloneBrain();
        if (b == null) {
            return null;
        }
        List<ItemStack> have = new ArrayList<>();
        for (ItemStack s : self.getInventory().items) {
            if (!s.isEmpty()) {
                have.add(s);
            }
        }
        if (have.isEmpty()) {
            return null;
        }
        StackedContents contents = new StackedContents();
        self.getInventory().fillStackedContents(contents);
        for (Entry e : index(self)) {
            ItemStack r = e.result();
            if (deferEarlyTool(self,r.getItem()) || r.isEmpty() || r.is(Tags.Items.STORAGE_BLOCKS) || b.knowsItem(e.key())) {
                continue;
            }
            if (!tableAccess && !e.recipe().canCraftInDimensions(2, 2)) {
                continue;
            }
            boolean ok = true;
            for (var ing : e.recipe().getIngredients()) {
                if (ing.isEmpty()) {
                    continue;
                }
                boolean found = false;
                for (ItemStack h : have) {
                    if (ing.test(h)) {
                        found = !PRECIOUS.contains(h.getItem()) && !essential(h);
                        break;
                    }
                }
                if (!found) {
                    ok = false;
                    break;
                }
            }
            if (ok && contents.canCraft(e.recipe(), null)) {
                curiosityRecipe = e.recipe();
                return curiosityRecipe;
            }
        }
        return null;
    }

    /** Materials still needed for tools / stations: not to be spent on curiosities. */
    private boolean essential(ItemStack h) {
        if (h.is(Items.STICK)) {
            return count(self, Items.STICK) < 10;
        }
        if (h.is(ItemTags.STONE_CRAFTING_MATERIALS)) {
            return stoneNeeded(self) > 0 || cobble(self) < 16;
        }
        if (h.is(ItemTags.PLANKS)) {
            return countTag(self, ItemTags.PLANKS) < 6 && countTag(self, ItemTags.LOGS) == 0;
        }
        if (h.is(Items.IRON_INGOT) || h.is(Items.GOLD_INGOT)) {
            return h.getCount() < 6 || h.is(Items.IRON_INGOT) && Progression.ironNeed(self) > 0; // (soak: minecarts, and nobody with armour on)
        }
        return false;
    }

    private boolean knows(CraftingRecipe r) {
        com.rlclones.ai.brain.Brain b = ((com.rlclones.clone.ClonePlayer) self).getCloneBrain();
        return b != null && b.knowsItem(Discovery.keyOf(r.getResultItem(self.serverLevel().registryAccess())));
    }

    public static boolean canCraft(Player p, CraftingRecipe r) {
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && c.controller().crafting().blocked(r)) {
            return false;
        }
        StackedContents contents = new StackedContents();
        p.getInventory().fillStackedContents(contents);
        return contents.canCraft(r, null);
    }

    /** Real crafting recipes usable for cooperative armor production; no hard-coded material IDs. */
    public static List<CraftingRecipe> armorRecipes(ServerPlayer receiver){
        return index(receiver).stream().filter(e->e.result().getItem() instanceof ArmorItem&&(!(receiver instanceof com.rlclones.clone.ClonePlayer c)||!c.controller().crafting().blocked(e.recipe()))&&armorImproves(receiver,e.result())&&e.recipe().canCraftInDimensions(3,3))
                .sorted(java.util.Comparator.<Entry>comparingInt(e->(int)e.recipe().getIngredients().stream().filter(g->!g.isEmpty()).count()).thenComparing(e->e.recipe().getId().toString())).map(Entry::recipe).toList();
    }
    public static boolean armorWorkshop(Player p){return count(p,Items.CRAFTING_TABLE)>0||tableNearby(p)||woodUnits(p)>=4;}

    private record Entry(CraftingRecipe recipe, ItemStack result, String key) {
    }

    private static long recipeGeneration;
    public static void invalidateRecipes() {
        cacheOwner = null;
        modOwner = null;
        cache = List.of();
        recipesByOutput = java.util.Map.of();
        modGear = List.of();
        freeGear = List.of();
        modGearByIngredient = java.util.Map.of();
        recipeGeneration++;
    }

    private static Object cacheOwner;
    private static List<Entry> cache = List.of();
    private static java.util.Map<Item,List<Entry>> recipesByOutput = java.util.Map.of();

    private static List<Entry> index(ServerPlayer p) {
        var manager = p.serverLevel().getRecipeManager();
        if (cacheOwner != manager) {
            List<Entry> list = new ArrayList<>();
            for (CraftingRecipe r : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
                if (!r.isSpecial()) {
                    ItemStack made = r.getResultItem(p.serverLevel().registryAccess());
                    list.add(new Entry(r, made, Discovery.keyOf(made)));
                }
            }
            var outputs=new java.util.IdentityHashMap<Item,List<Entry>>();
            for(Entry e:list)outputs.computeIfAbsent(e.result().getItem(),k->new ArrayList<>()).add(e);
            recipesByOutput=outputs;
            cache = list;
            cacheOwner = manager;
        }
        return cache;
    }

    /** Distinct items that can be crafted with {@code stack} as one of the ingredients (vanilla + modded recipes). */
    private static List<Entry> usesFrom;
    private static final java.util.Map<Item, List<ItemStack>> USES = new java.util.IdentityHashMap<>();

    public static List<ItemStack> usesOf(ServerPlayer p, ItemStack stack) {
        List<Entry> recipes = index(p);
        if (stack.isEmpty() || stack.hasTag()) {
            return readUses(recipes, stack);
        }
        if (usesFrom != recipes) { // (other recipes: read anew)
            usesFrom = recipes;
            USES.clear();
        }
        return new ArrayList<>(USES.computeIfAbsent(stack.getItem(), i -> readUses(recipes, stack)));
    }

    private static List<ItemStack> readUses(List<Entry> recipes, ItemStack stack) {
        List<ItemStack> out = new ArrayList<>();
        java.util.Set<Item> seen = new java.util.HashSet<>();
        for (Entry e : recipes) {
            if (e.result().isEmpty() || seen.contains(e.result().getItem()) || e.result().is(stack.getItem())) {
                continue;
            }
            for (var ing : e.recipe().getIngredients()) {
                if (!ing.isEmpty() && ing.test(stack)) {
                    seen.add(e.result().getItem());
                    out.add(e.result());
                    break;
                }
            }
        }
        return out;
    }

    public static List<CraftingRecipe> recipesFor(ServerPlayer p, java.util.function.Predicate<ItemStack> result) {
        List<CraftingRecipe> out = new ArrayList<>();
        for (Entry e : index(p)) {
            if (!deferEarlyTool(p,e.result().getItem()) && result.test(e.result())) {
                out.add(e.recipe());
            }
        }
        return out;
    }

    /** Exact item queries keep the same recipe ordering and current equipment restrictions. */
    public static List<CraftingRecipe> recipesForItem(ServerPlayer p, Item item) {
        if(item==Items.AIR)return recipesFor(p,s->s.is(item));
        index(p);
        List<CraftingRecipe> out=new ArrayList<>();
        if(deferEarlyTool(p,item))return out;
        for(Entry e:recipesByOutput.getOrDefault(item,List.of()))if(e.result().is(item))out.add(e.recipe());
        return out;
    }
    @Nullable
    private static CraftingRecipe craftableItem(ServerPlayer p, Item item) {
        return firstCraftable(p,recipesForItem(p,item));
    }
    @Nullable
    private static CraftingRecipe craftable(ServerPlayer p, java.util.function.Predicate<ItemStack> result) {
        return firstCraftable(p,recipesFor(p,result));
    }
    @Nullable
    private static CraftingRecipe firstCraftable(ServerPlayer p,List<CraftingRecipe> recipes) {
        CraftingRecipe first = null;
        for (CraftingRecipe r : recipes) {
            if (canCraft(p, r)) {
                return r;
            }
            if (first == null) {
                first = r;
            }
        }
        if (first != null) {
            noteMissing(p, first); // wanted and could not be made: what was lacking is dearer to this clone from now on
        }
        return null;
    }

    /** The ingredients of {@code r} that nothing in the bag fits: noted as short (the price the clone puts on them rises, see ItemValue). */
    private static void noteMissing(ServerPlayer p, CraftingRecipe r) {
        for (net.minecraft.world.item.crafting.Ingredient ing : r.getIngredients()) {
            if (ing.isEmpty()) {
                continue;
            }
            boolean have = false;
            for (ItemStack s : p.getInventory().items) {
                if (!s.isEmpty() && ing.test(s)) {
                    have = true;
                    break;
                }
            }
            if (!have) {
                ItemStack[] options = ing.getItems();
                if (options.length > 0) {
                    ItemValue.noteShort(p, options[0].getItem());
                }
            }
        }
    }

    /** An eye of ender, or the powder for it: rods and pearls are for nothing else and it takes no table, so at once, whatever else is wanted (home from the Nether; till then the pearls go to one of them). */
    @Nullable
    private static CraftingRecipe eye(ServerPlayer p) {
        return p.level().dimension() == net.minecraft.world.level.Level.NETHER || !hasItem(p, Items.ENDER_PEARL) || count(p, Items.ENDER_EYE) >= Endgame.EYES + 3 ? null
                : craftableItem(p, hasItem(p, Items.BLAZE_POWDER) ? Items.ENDER_EYE : Items.BLAZE_POWDER);
    }

    public boolean eyesPending() {
        return eye(self) != null;
    }

    /** Next recipe to craft (all ingredients in the inventory), or null. */
    @Nullable
    public static CraftingRecipe plan(ServerPlayer p) {
        CraftingRecipe eye = eye(p);
        if (eye != null) {
            return eye;
        }
        List<Item> wanted = wanted(p);
        boolean haveTable = count(p, Items.CRAFTING_TABLE) > 0;
        boolean noRoom = p instanceof com.rlclones.clone.ClonePlayer nc && nc.controller() != null && nc.controller().crafting().noRoomHere();
        boolean tableAccess = haveTable && !noRoom || tableNearby(p);
        Item forced = p instanceof com.rlclones.clone.ClonePlayer fc && fc.controller() != null ? fc.controller().crafting().forcedTarget : null;
        if (satisfied(p, forced)) {
            if (p instanceof com.rlclones.clone.ClonePlayer fc && fc.controller().crafting().forging) {
                return null; // (one of it, and on to the next: two shields took the iron of the pickaxe)
            }
            forced = null;
        }
        if (forced == null && tierOf(p, PickaxeItem.class) < 0) {
            forced = pickaxeUpgrade(p); // none left (it broke down in the tunnel): before a furnace, torches and the rest (soak: 18 raw iron in the bag, a furnace planned, no pickaxe for 6000 ticks)
        }
        if (forced instanceof PickaxeItem || forced instanceof ArmorItem || forced != null && p instanceof com.rlclones.clone.ClonePlayer fc && fc.controller().crafting().forging) {
            wanted = List.of(forced); // a pickaxe for the mining at hand: nothing else may eat up its materials
        } else if (furnaceWanted(p)) {
            // raw meat / ore in the bag and the stone for a furnace: the furnace comes before anything else made of stone
            if (tableAccess) {
                CraftingRecipe r = craftableItem(p, Items.FURNACE);
                if (r != null) {
                    return r;
                }
            } else if (countTag(p, ItemTags.PLANKS) >= 4) {
                CraftingRecipe r = craftableItem(p, Items.CRAFTING_TABLE);
                if (r != null) {
                    return r;
                }
            } else if (countTag(p, ItemTags.LOGS) > 0) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.PLANKS));
                if (r != null) {
                    return r;
                }
            }
        }
        if (!(forced instanceof ArmorItem) && p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && c.controller().swamALot() && Boating.boatSlot(p) < 0) {
            // a boat first: keep the wood for it (5 planks + a table) instead of spending it on other things
            for (Item boat : BOATS) {
                for (CraftingRecipe r : recipesForItem(p, boat)) {
                    if (tableAccess && canCraft(p, r)) {
                        return r;
                    }
                }
            }
            int planks = countTag(p, ItemTags.PLANKS);
            int logs = countTag(p, ItemTags.LOGS);
            if (!tableAccess && planks >= 4 && planks + logs * 4 >= 9) {
                CraftingRecipe r = craftableItem(p, Items.CRAFTING_TABLE);
                if (r != null) {
                    return r;
                }
            }
            if (logs > 0 && planks < (tableAccess ? 5 : 9)) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.PLANKS));
                if (r != null) {
                    return r;
                }
            }
        }
        for (Item item : wanted) {
            for (CraftingRecipe r : recipesForItem(p, item)) {
                if ((tableAccess || r.canCraftInDimensions(2, 2)) && canCraft(p, r)) {
                    return r;
                }
            }
        }
        // one button for every TNT, to set it off with
        if (count(p, Items.TNT) > countTag(p, ItemTags.BUTTONS)) {
            CraftingRecipe r = craftable(p, s -> s.is(ItemTags.BUTTONS));
            if (r != null) {
                return r;
            }
        }
        boolean wantsTools = !wanted.isEmpty();
        int planks = countTag(p, ItemTags.PLANKS);
        int logs = countTag(p, ItemTags.LOGS);
        int sticks = count(p, Items.STICK);
        if (wantsTools && !haveTable && planks >= 4 && !tableNearby(p)) {
            CraftingRecipe r = craftableItem(p, Items.CRAFTING_TABLE);
            if (r != null) {
                return r;
            }
        }
        if (wantsTools && sticks < 2 && planks >= 2) {
            CraftingRecipe r = craftableItem(p, Items.STICK);
            if (r != null) {
                return r;
            }
        }
        if (logs > 0 && (planks < 8 || logs > 8 && planks < Builder.BLOCKS)) { // (and a house wants ~55 blocks: logs beyond 8 kept for the log-only recipes become planks)
            CraftingRecipe r = craftable(p, s -> s.is(ItemTags.PLANKS));
            if (r != null) {
                return r;
            }
        }
        if (count(p, Items.FURNACE) == 0 && cobble(p) >= furnaceStone(p) && !furnaceNearby(p)) {
            CraftingRecipe r = craftableItem(p, Items.FURNACE);
            if (r != null) {
                return r;
            }
        }
        // fences and a gate for a chicken pen when there is wood to spare
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && tableAccess) {
            if (c.controller().animals().needsFences()) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.WOODEN_FENCES));
                if (r != null) {
                    return r;
                }
                if (count(p, Items.STICK) < 2) {
                    r = craftableItem(p, Items.STICK);
                    if (r != null) {
                        return r;
                    }
                }
            }
            if (c.controller().animals().needsGate()) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.FENCE_GATES));
                if (r != null) {
                    return r;
                }
                if (count(p, Items.STICK) < 4) {
                    r = craftableItem(p, Items.STICK);
                    if (r != null) {
                        return r;
                    }
                }
            }
        }
        // R-57: a hut with no automatic door yet: a door and two pressure plates for it
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && tableAccess && c.controller().persona().wantsAutoDoor()) {
            if (countTag(p, ItemTags.WOODEN_DOORS) < 1) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.WOODEN_DOORS));
                if (r != null) {
                    return r;
                }
            }
            if (countTag(p, ItemTags.WOODEN_PRESSURE_PLATES) < 2) {
                CraftingRecipe r = craftable(p, s -> s.is(ItemTags.WOODEN_PRESSURE_PLATES));
                if (r != null) {
                    return r;
                }
            }
        }
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && tableAccess && c.controller().bedding().bedWanted()) {
            CraftingRecipe r = craftable(p, s -> s.is(ItemTags.BEDS));
            if (r != null) {
                return r; // wool from the sheep: a bed for the base (the respawn point)
            }
        }
        // curiosity: make something never made before (cheap materials only)
        if (p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null) {
            return c.controller().crafting().curiosity(tableAccess);
        }
        return null;
    }

    /** No furnace anywhere near, the cobblestone for one (8) and something worth smelting in the bag. */
    public static boolean furnaceWanted(Player p) {
        return count(p, Items.FURNACE) == 0 && cobble(p) >= furnaceStone(p) && (!furnaceNearby(p) || furnaceShort(p)) && !smeltables(p).isEmpty();
    }

    /** Can this pickaxe be made right now from what is in the bag (sticks, the head material, a table here or in the bag)? */
    private static boolean tableToBeHad(Player p) {
        return count(p, Items.CRAFTING_TABLE) > 0 || tableNearby(p) || countTag(p, ItemTags.PLANKS) + countTag(p, ItemTags.LOGS) * 4 >= 4;
    }

    public static boolean makeable(Player p, Item pick) {
        int wood = countTag(p, ItemTags.PLANKS) + countTag(p, ItemTags.LOGS) * 4;
        int need = (count(p, Items.STICK) >= 2 ? 0 : 2) + (count(p, Items.CRAFTING_TABLE) > 0 || tableNearby(p) ? 0 : 4);
        if (pick == Items.WOODEN_PICKAXE) {
            need += 3;
        } else if (pick == Items.STONE_PICKAXE) {
            if (cobble(p) < 3) {
                return false;
            }
        } else if (pick == Items.IRON_PICKAXE) {
            if (count(p, Items.IRON_INGOT) < 3) {
                return false;
            }
        } else if (pick == Items.DIAMOND_PICKAXE) {
            if (count(p, Items.DIAMOND) < 3) {
                return false;
            }
        } else {
            return false;
        }
        return wood >= need;
    }

    /** The stone there must be for a furnace: far from home also that for three pickaxes. */
    private static int furnaceStone(Player p) {
        return Equipment.farAfield(p) ? 17 : 8;
    }

    /** Planks, counting each log as four. */
    public static int woodUnits(Player p) {
        return countTag(p, ItemTags.PLANKS) + countTag(p, ItemTags.LOGS) * 4;
    }

    /** A stone sword / axe / shovel / hoe the clone does not have a stone (or better) one of, with the cobblestone and wood for it in the bag (null = none). */
    @Nullable
    private static Item stoneToolUpgrade(Player p) {
        if (cobble(p) < 1 || woodUnits(p) + count(p, Items.STICK) < 2) {
            return null;
        }
        boolean table = count(p, Items.CRAFTING_TABLE) > 0 || tableNearby(p) || woodUnits(p) >= 4;
        if (!table) {
            return null;
        }
        if (Equipment.farAfield(p)) { // no furnace needed out there, and no axe, shovel or hoe: the stone is for pickaxes
            return cobble(p) >= 3 && Equipment.wantsStonePickaxe(p) ? Items.STONE_PICKAXE
                    : cobble(p) >= 2 && bestWeapon(p) < Equipment.attackDamage(new ItemStack(Items.STONE_SWORD)) - 0.01 ? Items.STONE_SWORD : null;
        }
        if (tierOf(p, PickaxeItem.class) < 1 || count(p, Items.FURNACE) == 0 && !furnaceNearby(p) && cobble(p) < 12) {
            return null; // the stone pickaxe and the furnace come first (their cobblestone is not spent on the lesser tools)
        }
        int spare = cobble(p);
        if (spare >= 3 && Equipment.wantsStonePickaxe(p) && Progression.digWanted(p)) {
            return Items.STONE_PICKAXE; // the iron one is kept for what needs it
        }
        if (bestWeapon(p) < Equipment.attackDamage(new ItemStack(Items.STONE_SWORD)) - 0.01 && spare >= 2) {
            return Items.STONE_SWORD;
        }
        if (tierOf(p, AxeItem.class) < 1 && spare >= 3) {
            return Items.STONE_AXE;
        }
        if (!deferEarlyTool(p,Items.STONE_SHOVEL)&&tierOf(p, net.minecraft.world.item.ShovelItem.class) == 0 && spare >= 1) {
            return Items.STONE_SHOVEL;
        }
        if (!deferEarlyTool(p,Items.STONE_HOE)&&tierOf(p, HoeItem.class) == 0 && spare >= 2) {
            return Items.STONE_HOE;
        }
        return null;
    }

    /** The best pickaxe better than the one in the bag that can be made right now (null = none). */
    @Nullable
    public static Item pickaxeUpgrade(Player p) {
        int have = tierOf(p, PickaxeItem.class);
        for (Item it : PICKAXES) {
            if (((TieredItem) it).getTier().getLevel() > have && makeable(p, it)) {
                return it;
            }
        }
        return null;
    }

    /** One line for the soak log: what crafting would do now and why it may not. */
    public String trace() {
        Item up = pickaxeUpgrade(self);
        CraftingRecipe r = plan(self);
        boolean bag = count(self, Items.CRAFTING_TABLE) > 0;
        return "plan=" + (r == null ? "-" : r.getResultItem(self.level().registryAccess()).getItem()) + " up=" + (up == null ? "-" : up)
                + " forced=" + forcedTarget + " table=" + (bag ? "bag" : tableNearby(self) ? "near" : "no") + " cobble=" + cobble(self)
                + " giveUps=" + giveUps + " furnace=" + (furnace == null ? "-" : furnace.toShortString() + " ready in " + (furnaceReadyAt - self.level().getGameTime())) + " own=" + ownFurnace
                + " done=" + doneFurnace() + " avoided=" + badStations + " place=[" + placeDebug + "]" + " planks=" + countTag(self, ItemTags.PLANKS) + " logs=" + countTag(self, ItemTags.LOGS) + " sticks=" + count(self, Items.STICK);
    }

    /** Coal or charcoal and a stick (or the wood for one): a torch can be made in the hand. */
    public static boolean torchMakeable(Player p) {
        return count(p, Items.COAL) + count(p, Items.CHARCOAL) > 0
                && (count(p, Items.STICK) > 0 || countTag(p, ItemTags.PLANKS) >= 2 || countTag(p, ItemTags.LOGS) > 0);
    }

    /** Any kind of bucket in the bag (one is enough: never a second). */
    public static boolean hasBucket(Player p) {
        for (ItemStack s : p.getInventory().items) {
            if (s.getItem() instanceof net.minecraft.world.item.BucketItem || s.getItem() instanceof net.minecraft.world.item.MilkBucketItem
                    || s.getItem() instanceof net.minecraft.world.item.SolidBucketItem) {
                return true;
            }
        }
        return false;
    }

    /** Never had a bucket yet and the iron for one. */
    public static boolean firstBucketWanted(Player p) {
        return !hasBucket(p) && count(p, Items.IRON_INGOT) >= 3 && p instanceof com.rlclones.clone.ClonePlayer c && c.getCloneBrain() != null
                && !c.getCloneBrain().hasFlag("had_bucket");
    }

    /** Raw meat / ore in the bag and no furnace in it or near: one is wanted before the catch is eaten raw. */
    public boolean furnaceFirst() {
        return count(self, Items.FURNACE) == 0 && !furnaceNearby(self) && !smeltables(self).isEmpty();
    }

    /** The materials for a better pickaxe (stone / iron / diamond, three of them) are in the bag and only the wood (sticks, a table) is lacking. */
    public static boolean pickaxeWoodShort(Player p) {
        int have = tierOf(p, PickaxeItem.class);
        if (have < 0) {
            return false;
        }
        for (Item it : PICKAXES) {
            int tier = ((TieredItem) it).getTier().getLevel();
            if (tier <= have) {
                continue;
            }
            boolean mats = it == Items.STONE_PICKAXE ? cobble(p) >= 3 : it == Items.IRON_PICKAXE ? count(p, Items.IRON_INGOT) >= 3
                    : it == Items.DIAMOND_PICKAXE && count(p, Items.DIAMOND) >= 3;
            if (mats && !makeable(p, it)) {
                return true;
            }
        }
        return false;
    }

    /** About to dig for iron / diamonds with a pickaxe and under six planks' worth of wood (sticks 2 + a table 4) to make a new one when it wears out deep down (soak: tier 0, no wood, stuck at y 16-38). */
    public static boolean spareWoodShort(Player p) {
        return tierOf(p, PickaxeItem.class) >= 0 && Progression.digWanted(p) && woodUnits(p) + count(p, Items.STICK) / 2 < 6;
    }

    /** A better pickaxe, or a stone sword / axe / shovel / hoe, can be made right now: asked for first thing (the forced target is set to it). */
    public boolean toolsPending() {
        Item up = pickaxeUpgrade(self);
        Item tool = up == null ? stoneToolUpgrade(self) : null;
        if (up == null && tool == null) {
            return false;
        }
        if (forcedTarget == null) {
            forcedTarget = up != null ? up : tool;
        }
        return true;
    }

    /** Crafting that should not wait for the policy to get round to it (a furnace for the raw food/ore, the first bucket, a pickaxe for mining). */
    private long armorUrgentAt = -1000;
    public boolean urgent() {
        if (forcedTarget instanceof PickaxeItem) {
            return true;
        }
        Item up = pickaxeUpgrade(self);
        long now = self.level().getGameTime();
        if (up != null && now - upgradeAt >= 100) {
            // a better pickaxe can be made right now: nothing else may eat its wood / stone first
            upgradeAt = now;
            if (forcedTarget == null) {
                forcedTarget = up;
            }
            return true;
        }
        Item tool = stoneToolUpgrade(self);
        if (tool != null && now - toolUpgradeAt >= 100) {
            toolUpgradeAt = now; // wooden sword / axe / shovel / hoe and the cobblestone for the stone one: not left to chance
            if (forcedTarget == null) {
                forcedTarget = tool;
            }
            return true;
        }
        if ((smeltWork() || furnaceReady() || doneFurnace() != null) && now - smeltUrgentAt >= 100) {
            smeltUrgentAt = now; // raw iron / raw meat in the bag and a furnace to use (or a batch waiting in it): not left to chance
            return true;
        }
        boolean tableAccess = count(self, Items.CRAFTING_TABLE) > 0 || tableNearby(self) || countTag(self, ItemTags.PLANKS) + countTag(self, ItemTags.LOGS) * 4 >= 4;
        if (tableAccess && now - armorUrgentAt >= 100) {
            armorUrgentAt = now;
            if (forcedTarget == null && craftableArmor(self)) return true;
        }
        return tableAccess && (furnaceWanted(self) || firstBucketWanted(self)) || stationToPlace() == Items.FURNACE;
    }

    /** For the soak log: why smelting does or does not happen. */
    public String smeltTrace() {
        return "smelt[work=" + smeltWork() + " ready=" + furnaceReady() + " items=" + smeltables(self).size() + " fuel=" + fuelSlot(self)
                + " near=" + (nearest(Perception.BlockKind.FURNACE, 24) != null) + " bag=" + count(self, Items.FURNACE) + " at=" + furnace
                + " blocked=" + (self.level().getGameTime() < stationBlockedUntil) + "]";
    }

    // Perception is per clone; the static planner only knows about stations the player can see right now.
    static boolean tableNearby(Player p) {
        return p instanceof com.rlclones.clone.ClonePlayer c
                && c.controller().crafting().reachable(Senses.nearestBlock(c.controller().perception(), p, Perception.BlockKind.TABLE, 24)); // (a table no walk gets to is no table: another is made)
    }

    private static boolean furnaceNearby(Player p) {
        return p instanceof com.rlclones.clone.ClonePlayer c
                && Senses.nearestBlock(c.controller().perception(), p, Perception.BlockKind.FURNACE, 24) != null;
    }

    private static boolean usefulSmeltResult(ItemStack out) {
        return out.isEdible() || out.is(Tags.Items.INGOTS);
    }

    // Only exact, simple vanilla smelting recipes can be classified by input Item.
    // Custom Forge recipes/ingredients and ambiguous matches keep vanilla lookup semantics.
    public static void invalidateSmeltingIndex(){smeltingOwner=null;smeltingIndex=null;}
    private static Object smeltingOwner;
    private static long smeltingGeneration = Long.MIN_VALUE;
    private static java.util.Map<Item, List<SmeltingRecipe>> smeltingIndex;
    private static java.util.Map<Item,List<SmeltingRecipe>> smeltingIndex(ServerLevel level) {
        var manager=level.getRecipeManager();
        if(smeltingOwner==manager&&smeltingGeneration==recipeGeneration)return smeltingIndex;
        java.util.Map<Item,List<SmeltingRecipe>> next=new java.util.IdentityHashMap<>();
        for(SmeltingRecipe recipe:manager.getAllRecipesFor(RecipeType.SMELTING)){
            var ingredients=recipe.getIngredients();
            if(recipe.getClass()!=SmeltingRecipe.class||ingredients.size()!=1
                    ||ingredients.get(0).getClass()!=net.minecraft.world.item.crafting.Ingredient.class
                    ||!ingredients.get(0).isSimple()){
                next=null;break;
            }
            for(ItemStack input:ingredients.get(0).getItems()){
                var entries=next.computeIfAbsent(input.getItem(),k->new java.util.ArrayList<>());
                if(!entries.contains(recipe))entries.add(recipe);
            }
        }
        smeltingOwner=manager;smeltingGeneration=recipeGeneration;smeltingIndex=next;
        return next;
    }
    private static boolean usefulSmeltInput(ServerLevel level,ItemStack stack,java.util.Map<Item,List<SmeltingRecipe>> index){
        if(index!=null){
            var candidates=index.get(stack.getItem());
            if(candidates==null)return false;
            if(candidates.size()==1){
                var recipe=candidates.get(0);
                if(recipe.getIngredients().get(0).test(stack))return usefulSmeltResult(recipe.getResultItem(level.registryAccess()));
            }
        }
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.SMELTING,new SimpleContainer(stack.copy()),level);
        return recipe.isPresent()&&usefulSmeltResult(recipe.get().getResultItem(level.registryAccess()));
    }

    /** Inventory slots holding something worth smelting (raw ores, raw meat). */
    private static List<Integer> smeltables(Player p) {
        List<Integer> out = new ArrayList<>();
        ServerLevel level = (ServerLevel) p.level();
        Inventory inv = p.getInventory();
        int logAt = -1;
        Integer spare = null;
        var recipes=smeltingIndex(level);
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.is(ItemTags.LOGS)) {
                if(spare==null)spare=spareLogs(p);
                if (spare > 0 && logAt < 0) {
                    logAt = i; // R-21: charcoal from spare logs (nothing else to burn): after everything else
                }
                continue;
            }
            if (s.isEmpty()) {
                continue;
            }
            if (usefulSmeltInput(level,s,recipes)) {
                out.add(s.is(Items.RAW_IRON) ? 0 : out.size(), i); // (iron before copper and the rest: the pickaxe hangs on it)
            }
        }
        if (logAt >= 0) {
            out.add(logAt);
        }
        return out;
    }

    /** Logs beyond the 8 kept for tables / tools / ladders, when there is no coal or charcoal (at most 8). */
    private static int spareLogs(Player p) {
        if (count(p, Items.COAL) + count(p, Items.CHARCOAL) > 0) {
            return 0;
        }
        return Math.min(32, countTag(p, ItemTags.LOGS) - (lightShort(p) ? 2 : 8));
    }

    /** Iron / diamonds to dig for and neither a torch nor anything to make one from: a few logs go into the furnace for charcoal. */
    private static boolean lightShort(Player p) {
        return count(p, Items.TORCH) + count(p, Items.SOUL_TORCH) + count(p, Items.COAL) + count(p, Items.CHARCOAL) == 0
                && tierOf(p, PickaxeItem.class) >= 1 && Progression.digWanted(p);
    }

    /** No light for a dig, a furnace to make charcoal in (or the stone for one), and either the logs for it are still to be had or they are in the fire. */
    public boolean lightFirst() {
        return lightShort(self) && (furnaceBusy() || countTag(self, ItemTags.LOGS) < 7 && (furnaceNearby(self) || count(self, Items.FURNACE) > 0 || cobble(self) >= 8));
    }

    /** What goes under the furnace next, or -1. */
    public static int fuelSlot(Player p) {
        Inventory inv = p.getInventory();
        int best = -1;
        int saplings = -1;
        boolean woodShort = woodUnits(p) < 10 && tierOf(p, PickaxeItem.class) == 1;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.isEmpty() || Equipment.isLauncher(s) || s.is(Items.FISHING_ROD) /* (they burn too: soak, new bows under a copper ingot, and nobody had one left for the dragon) */ || s.is(ItemTags.LOGS) || s.is(Items.BLAZE_ROD) /* (burns, and is what it went to the Nether for) */ || !AbstractFurnaceBlockEntity.isFuel(s)) {
                continue;
            }
            if (woodShort && (s.is(ItemTags.PLANKS) || s.is(Items.STICK) || s.is(Items.CRAFTING_TABLE))) {
                continue; // (soak: three of twelve with iron in the bag and not a stick left for the pickaxe)
            }
            if (s.is(Items.COAL) || s.is(Items.CHARCOAL)) {
                return i;
            }
            if (s.is(ItemTags.SAPLINGS) && s.getCount() >= 5) {
                saplings = i; // a heap of saplings (more than the few kept for planting): fuel, before the planks / sticks / tools that also burn
            } else if (best < 0 && !s.is(Items.LAVA_BUCKET) && !s.is(ItemTags.SAPLINGS)) {
                best = i;
            }
        }
        if (saplings >= 0) {
            return saplings;
        }
        if (best < 0 && spareLogs(p) > 0) {
            for (int i = 0; i < inv.items.size(); i++) {
                if (inv.items.get(i).is(ItemTags.LOGS)) {
                    return i; // R-21: nothing else burns: a spare log fires the furnace (it makes the charcoal)
                }
            }
        }
        if (best < 0) {
            for (int i = 0; i < inv.items.size(); i++) {
                if (inv.items.get(i).is(Items.LAVA_BUCKET)) {
                    return i; // a bucket of lava smelts 100 items
                }
            }
        }
        return best;
    }

    /** The furnace nearby is still cooking and the bag holds more of the same: add it (smelting goes on while we do other things). */
    private boolean topUp() {
        if (self.level().getGameTime() < topUpAt || furnace == null || furnaceItem == null || self.blockPosition().distSqr(furnace) > 8 * 8 || self.level().getGameTime() >= furnaceReadyAt) {
            return false;
        }
        return !new ItemStack(furnaceItem).is(ItemTags.LOGS) && count(self, furnaceItem) > 0;
    }

    private boolean smeltWork() {
        validateFurnace();
        if (topUp()) {
            return true;
        }
        return self.level().getGameTime() >= stationBlockedUntil && (furnace == null || furnaceFar()) && !smeltables(self).isEmpty() && fuelSlot(self) >= 0
                && (nearest(Perception.BlockKind.FURNACE, 24) != null || count(self, Items.FURNACE) > 0 && !noRoomHere());
    }

    // ================================================================== execution

    /** State for diagnostics. */
    public String debug() {
        StringBuilder inv = new StringBuilder();
        for (ItemStack s : self.getInventory().items) {
            if (!s.isEmpty()) {
                inv.append(s.getCount()).append(' ').append(s.getItem()).append(',');
            }
        }
        return "stage=" + stage + " recipe=" + (recipe == null ? null : recipe.getId()) + " crafted=" + crafted + " timer=" + timer
                + " actions=" + actions + " station=" + station + " inv=" + inv;
    }

    public void reset() {
        awayTicks = 0;
        awayTarget = null;
        placeOnly = false;
        placeItem = null;
        another = false;
        closeUi();
        stage = 0;
        timer = 0;
        actions = 0;
        recipe = null;
        station = null;
        smelting = false;
    }

    private void closeUi() {
        if (self.containerMenu != self.inventoryMenu) {
            self.closeContainer();
        }
        clearInventoryGrid();
    }

    /** Advance the crafting job by one tick. */
    public Status tick() {
        timer++;
        if (timer > 400 || actions > 12) {
            if (stage == 2 && station != null && timer > 400 && (!crowded() || ++crowdedMisses > 2)) {
                crowdedMisses = 0;
                // walked the whole time and never got to the table / furnace (it is across a pit, on another level): not that one for a while, and this
                // counts as a failure (it used to end quietly, and the same walk was chosen again for hours: soak, a clone with wood and stone and no pickaxe)
                avoidStation(station);
                return giveUp();
            }
            if (stage == 1) {
                noRoom();
                return giveUp(); // the station would not go down here: not the same again at once
            }
            reset();
            return Status.DONE;
        }
        switch (stage) {
            case 0 -> {
                return choose();
            }
            case 1 -> placeStation();
            case 2 -> walkAndOpen();
            case 3 -> workInUi();
            default -> {
                return stage < 0 ? giveUp() : done();
            }
        }
        return Status.WORKING;
    }

    private boolean forging;

    /** What the iron goes into on the spot: the pickaxe, then armour, the biggest piece first; null = there is all of it. */
    @Nullable
    public Item toForge() {
        if (!hasShield(self) && woodUnits(self) >= (count(self, Items.CRAFTING_TABLE) > 0 || tableNearby(self) ? 8 : 12) /* (six, and two for the sticks of a pickaxe) */ && count(self, Items.IRON_INGOT) + count(self, Items.RAW_IRON) >= 1) {
            return Items.SHIELD;
        }
        if (tierOf(self, PickaxeItem.class) < Tiers.IRON.getLevel()) {
            return Items.IRON_PICKAXE;
        }
        List<Item> better = new ArrayList<>();
        addArmorUpgrades(self, better);
        return FORGED.keySet().stream().filter(better::contains).findFirst().orElseGet(() -> tierOf(self, SwordItem.class) < Tiers.IRON.getLevel() ? Items.IRON_SWORD /* (without one it is not fit for the Nether) */ : self instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null ? c.controller().endgame().portalKit() : null);
    }

    private static final java.util.Map<Item, Integer> FORGED = new java.util.LinkedHashMap<>();
    static {
        FORGED.put(Items.IRON_CHESTPLATE, 8);
        FORGED.put(Items.IRON_LEGGINGS, 7);
        FORGED.put(Items.IRON_HELMET, 5);
        FORGED.put(Items.IRON_BOOTS, 4);
    }

    /** One tick of turning iron into a pickaxe or armour on the spot (a furnace put down, the iron smelted, the pickaxe made, and nothing else); false when something is lacking for it here. */
    public boolean forgeTick() {
        if (stage == 0) {
            enough = false;
            Item next = toForge();
            if (next == null) {
                return false;
            }
            int need = next == Items.IRON_SWORD ? 2 : next == Items.FLINT_AND_STEEL || next == Items.SHIELD ? 1 : FORGED.getOrDefault(next, 3);
            if (furnace != null && !furnaceFar()) {
                fires.add(furnace); // (a batch put in before the quest)
                furnace = null;
            }
            if (count(self, Items.IRON_INGOT) >= need) {
                if (next == Items.IRON_PICKAXE ? !makeable(self, next) : !tableToBeHad(self)) {
                    return false;
                }
                forcedTarget = next;
                enough = true;
            } else if (anotherFire()) {
                if (count(self, Items.FURNACE) == 0) {
                    forcedTarget = Items.FURNACE;
                } else {
                    smelting = true;
                    another = true;
                    stage = 1;
                }
            } else if (cooked(false) > 0 && count(self, Items.IRON_INGOT) + cooked(true) < need) {
                motor.stop(); // (as soon as there is enough of it for the next piece, not when the whole lot is done: soak, 22 pieces in one furnace, given up as hopeless after 4000 ticks of 4400)
                return true;
            } else if (count(self, Items.RAW_IRON) == 0 && ironDone() == null) {
                return false; // (not enough for the next piece)
            } else if (ironDone() == null && freeFurnace() != null) {
                smelting = true;
                station = freeFurnace();
                stage = 2;
            } else if (!smeltWork() && ironDone() == null && stationToPlace() == null) {
                if (!furnaceFirst() || cobble(self) < 8 || fuelSlot(self) < 0) {
                    return false;
                }
                forcedTarget = Items.FURNACE;
            }
        }
        forging = true;
        Status s = tick();
        forging = false;
        return s != Status.DONE || forcedTarget == null || !blocked(forcedTarget);
    }

    /** One tick of cooking the meat in the bag on the spot, in the same way (soak: raw it gives a third, and nine of sixteen came up from the ore for want of food); false when there is nothing to do or no fire to be had. */
    public boolean cookTick() {
        if (stage == 0) {
            enough = false;
            int meat = rawSlot();
            boolean raw = meat >= 0 && fuelSlot(self) >= 0;
            BlockPos pan = Senses.nearestBlock(perception, self, Perception.BlockKind.FURNACE, 5, p -> reachable(p) && self.level().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f
                    && (FoodAid.goodFood(f.getItem(2)) || cooks(f) || raw && f.getItem(0).isEmpty() && f.getItem(2).isEmpty()));
            if (pan != null && cooks((AbstractFurnaceBlockEntity) self.level().getBlockEntity(pan))) {
                motor.stop();
                return true;
            } else if (pan != null) {
                smelting = true;
                station = pan;
                stage = 2;
            } else if (!raw || self.level().getGameTime() < crampedUntil || noRoomHere()) {
                return false;
            } else if (count(self, Items.FURNACE) > 0) {
                smelting = true;
                another = true;
                stage = 1;
            } else if (cobble(self) >= 8 && tableToBeHad(self)) {
                forcedTarget = Items.FURNACE;
            } else {
                return false;
            }
        }
        int before = giveUps;
        forging = true;
        cooking = true;
        tick();
        forging = false;
        cooking = false;
        return giveUps == before;
    }

    private boolean cooking;

    private static boolean cooks(AbstractFurnaceBlockEntity f) {
        return Equipment.isRaw(f.getItem(0)) && (f.getBlockState().getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT) || !f.getItem(1).isEmpty());
    }

    private int rawSlot() {
        for (int i = 0; i < self.getInventory().items.size(); i++) {
            if (Equipment.isRaw(self.getInventory().items.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /** The furnaces the iron is in, and until when there is no room for one more. */
    private final java.util.Set<BlockPos> fires = new java.util.HashSet<>();
    private long crampedUntil;
    private boolean another;
    /** The iron for the next piece is in the bag. */
    private boolean enough;

    /** Pieces of iron in them: done, or still to do with something to burn. */
    private int cooked(boolean done) {
        int n = 0;
        for (var it = fires.iterator(); it.hasNext(); ) {
            BlockPos p = it.next();
            if (p.distSqr(self.blockPosition()) > 30 * 30 || !(self.level().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f) || f.getItem(0).isEmpty() && f.getItem(2).isEmpty()) {
                it.remove();
            } else if (done) {
                n += f.getItem(2).is(Items.IRON_INGOT) ? f.getItem(2).getCount() : 0;
            } else if (f.getBlockState().getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT) || !f.getItem(1).isEmpty()) {
                n += f.getItem(0).getCount();
            }
        }
        return n;
    }

    /** One close by with nothing in it, or iron. */
    @Nullable
    private BlockPos freeFurnace() {
        return Senses.nearestBlock(perception, self, Perception.BlockKind.FURNACE, 5, p -> reachable(p) && self.level().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f
                && (f.getItem(0).isEmpty() || f.getItem(0).is(Items.RAW_IRON)));
    }

    /** The nearest with iron ready to be taken out, ours or one that somebody left close by. */
    @Nullable
    private BlockPos ironDone() {
        return Senses.nearestBlock(perception, self, Perception.BlockKind.FURNACE, 30, p -> (fires.contains(p) || p.closerThan(self.blockPosition(), 8)) && reachable(p)
                && self.level().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f && f.getItem(2).is(Items.IRON_INGOT));
    }

    /** More iron in the bag than one fire does in a minute, coal for another one, and a furnace or the stone for it: side by side, up to four of them. */
    private boolean anotherFire() {
        return count(self, Items.RAW_IRON) > (fires.isEmpty() && freeFurnace() != null /* (the one that is 20 blocks off behind the rock is no use: 2400 ticks on the way to it) */ ? 6 : 0)
                && fires.size() < 4 && (fires.isEmpty() ? fuelSlot(self) >= 0 : count(self, Items.COAL) + count(self, Items.CHARCOAL) > 0)
                && (count(self, Items.FURNACE) > 0 || cobble(self) >= 24 && tableToBeHad(self)) && self.level().getGameTime() >= crampedUntil && !noRoomHere();
    }

    /** What is done out of the furnace, and its share of the iron in, with the coal for that much and no more. */
    private void stoke(AbstractContainerMenu menu) {
        if (!menu.getSlot(2).getItem().isEmpty()) {
            menu.clicked(2, 0, ClickType.QUICK_MOVE, self);
            smelted++;
            if (!menu.getSlot(2).getItem().isEmpty()) {
                avoidStation(station); // no room in the bag for it: not over and over
            }
        }
        int raw = cooking ? rawSlot() : self.getInventory().findSlotMatchingItem(new ItemStack(Items.RAW_IRON));
        if (cooking && raw >= 0 && menu.getSlot(0).getItem().isEmpty()) {
            loadSome(menu, raw, 0, 64);
        } else if (!cooking && raw >= 0 && (menu.getSlot(0).getItem().isEmpty() || menu.getSlot(0).getItem().is(Items.RAW_IRON))) {
            int more = self.level().getGameTime() < crampedUntil ? 0 : Math.min(3 - Math.min(3, fires.size()), Math.max(count(self, Items.FURNACE), cobble(self) / 16));
            int all = count(self, Items.RAW_IRON);
            loadSome(menu, raw, 0, all <= 6 ? all : (all + more) / (1 + more));
        }
        if (!cooking && raw >= 0 && !menu.getSlot(0).getItem().isEmpty() && !menu.getSlot(0).getItem().is(Items.RAW_IRON)) {
            avoidStation(station); // somebody's dinner is in it
        }
        int fuel = fuelSlot(self);
        if (fuel >= 0 && !menu.getSlot(0).getItem().isEmpty()) {
            int burn = Math.max(1, net.minecraftforge.common.ForgeHooks.getBurnTime(self.getInventory().items.get(fuel), net.minecraft.world.item.crafting.RecipeType.SMELTING));
            loadSome(menu, fuel, 1, (menu.getSlot(0).getItem().getCount() * 200 + burn - 1) / burn - menu.getSlot(1).getItem().getCount());
        }
        if (!cooking && !menu.getSlot(0).getItem().isEmpty()) {
            fires.add(station.immutable());
        }
        furnace = null; // (kept account of in fires)
        self.closeContainer();
    }

    /** So many out of a stack in the bag, one by one with the right button. */
    private void loadSome(AbstractContainerMenu menu, int inventoryIndex, int to, int n) {
        for (Slot slot : menu.slots) {
            if (n > 0 && slot.container == self.getInventory() && slot.getContainerSlot() == inventoryIndex) {
                menu.clicked(slot.index, 0, ClickType.PICKUP, self);
                for (int i = 0; i < n && !menu.getCarried().isEmpty(); i++) {
                    menu.clicked(to, 1, ClickType.PICKUP, self);
                }
                menu.clicked(slot.index, 0, ClickType.PICKUP, self);
                return;
            }
        }
    }

    private boolean blocked(Item item) {
        return self.level().getGameTime() < blockedUntil.getOrDefault(item, 0L);
    }

    private Status choose() {
        closeUi();
        station = null;
        boolean make = forging && enough && forcedTarget != null; // (the iron for it is in the bag: soak, 3000 ticks from one furnace to the next that had something in it, with fifteen ingots and nothing on)
        if (!make && furnaceReady()) {
            smelting = true;
            station = furnace;
            stage = 2;
            return Status.WORKING;
        }
        BlockPos done = make ? null : forging ? ironDone() : doneFurnace();
        if (done != null) {
            smelting = true;
            station = done; // what is cooked and left in a furnace is taken out
            stage = 2;
            return Status.WORKING;
        }
        Item toPlace = make ? null : stationToPlace();
        if (toPlace != null) {
            placeItem = toPlace;
            placeOnly = true;
            stage = 1;
            return Status.WORKING;
        }
        recipe = forging && forcedTarget == null ? null : plan(self);
        if (recipe != null) {
            smelting = false;
            if (recipe.canCraftInDimensions(2, 2)) {
                stage = 3;
                return Status.WORKING;
            }
            station = nearest(Perception.BlockKind.TABLE, 24);
            stage = station == null ? (count(self, Items.CRAFTING_TABLE) > 0 ? 1 : -1) : 2;
            return stage < 0 ? giveUp() : Status.WORKING;
        }
        if (smeltWork()) {
            smelting = true;
            station = ownFurnace != null && reachable(ownFurnace) && self.level().getBlockState(ownFurnace).getBlock() instanceof net.minecraft.world.level.block.AbstractFurnaceBlock ? ownFurnace : nearest(Perception.BlockKind.FURNACE, 24);
            stage = station == null ? 1 : 2;
            return Status.WORKING;
        }
        return done();
    }

    private Status done() {
        reset();
        return Status.DONE;
    }

    public boolean blocked(CraftingRecipe r) {
        if (blockedUntil.isEmpty()) {
            return false;
        }
        Long t = blockedUntil.get(r.getResultItem(self.serverLevel().registryAccess()).getItem());
        return t != null && self.level().getGameTime() < t;
    }

    /**
     * The round could not be carried out here (no room for a table, no way to the one seen): leave that recipe (or the
     * furnace work) alone for a while instead of starting it again every tick and getting nowhere.
     */
    private Status giveUp() {
        long now = self.level().getGameTime();
        if (recipe != null && !smelting) {
            blockedUntil.put(recipe.getResultItem(self.serverLevel().registryAccess()).getItem(), now + 300);
        }
        if (smelting || placeOnly) {
            stationBlockedUntil = now + 300;
        }
        if (smelting) {
            furnace = null; // could not get to it (or use it): it must not stop every later smelting
        }
        giveUps++;
        reset();
        return Status.DONE;
    }

    /** Put a crafting table / furnace on the ground next to us, like a player would. */
    private void placeStation() {
        Item item = placeItem != null ? placeItem : smelting ? Items.FURNACE : Items.CRAFTING_TABLE;
        int slot = -1;
        Inventory inv = self.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).is(item)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            stage = -1;
            return;
        }
        BlockPos existing = item == Items.FURNACE && (another || placeOnly && furnaceBusy()) ? null : existingStation(item); // (a busy furnace is no reason not to put down another)
        if (existing != null && reachable(existing)) {
            // one stands within a dozen blocks (not necessarily in view): use it, do not put down another beside it
            perception.noteBlock(existing);
            if (placeOnly) {
                placeOnly = false;
                placeItem = null;
                stage = 0;
            } else {
                station = existing;
                stage = 2;
            }
            return;
        }
        Equipment.select(self, slot);
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        if (awayTicks < 120 && stairSpaceAround(level, feet)) {
            awayTicks++;
            if (awayTarget == null) {
                awayTarget = spotAwayFromStairs(level, feet); // (looked for once: the search is not cheap)
            }
            BlockPos away = awayTarget;
            if (away != null) {
                motor.navigate(Vec3.atBottomCenterOf(away), 0.8, false); // at the mouth of a staircase: step off to where a station is no hindrance, then put it down
                if (motor.noPath()) {
                    awayTicks = 120; // no way there: into the wall here
                }
                return;
            }
        }
        if (nicheStation(level, feet, slot)) {
            return; // in a tunnel: into the wall, not into the way
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos spot = feet.relative(d);
            if (stairSpace(level, spot)) {
                continue; // not in the way of a staircase: the stairs would be cut about it, and cut again
            }
            if (level.getBlockState(spot).canBeReplaced() && level.getBlockState(spot.above()).canBeReplaced()
                    && !level.getBlockState(spot.below()).getCollisionShape(level, spot.below()).isEmpty()) {
                motor.lookAt(Vec3.atCenterOf(spot));
                if (motor.useOnTopFace(spot.below())) {
                    placed(spot);
                    return;
                }
            }
        }
        // no flat ground beside us (a tunnel, a pit): a table needs no support, so any free spot next to a solid face will do
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int up = 0; up <= 1; up++) {
                BlockPos spot = feet.relative(d).above(up);
                if (!stairSpace(level, spot) && level.getBlockState(spot).canBeReplaced() && motor.placeBlockAt(spot)) {
                    placed(spot);
                    return;
                }
            }
        }
        StringBuilder sb = new StringBuilder("feet=").append(level.getBlockState(feet).getBlock()).append(" below=").append(level.getBlockState(feet.below()).getBlock());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos spot = feet.relative(d);
            sb.append(' ').append(d.getName().charAt(0)).append('=').append(level.getBlockState(spot).getBlock()).append('/').append(level.getBlockState(spot.below()).getBlock());
        }
        placeDebug = sb.toString().replace("Block{minecraft:", "").replace("}", "");
        noRoom();
        stage = -1;
    }

    private void noRoom() {
        crampedUntil = self.level().getGameTime() + 1200;
        noRoomAt = self.blockPosition();
        noRoomUntil = self.level().getGameTime() + 2400;
    }

    private int awayTicks;
    private BlockPos awayTarget;

    /** The cell or one of the four beside it is where a staircase runs. */
    private boolean stairSpaceAround(ServerLevel level, BlockPos feet) {
        if (stairSpaceWide(level, feet)) {
            return true;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (stairSpaceWide(level, feet.relative(d))) {
                return true;
            }
        }
        return false;
    }

    /** The nearest standable cell (6 out at most, a step or two up or down) with no staircase in or beside it. */
    @javax.annotation.Nullable
    private BlockPos spotAwayFromStairs(ServerLevel level, BlockPos feet) {
        BlockPos best = null;
        int bestD = Integer.MAX_VALUE;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos p = feet.offset(dx, dy, dz);
                    int dist = dx * dx + dz * dz + dy * dy;
                    if (dist >= bestD || !level.isLoaded(p) || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                            || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                            || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty() || !level.getFluidState(p).isEmpty()
                            || stairSpaceAround(level, p)) {
                        continue;
                    }
                    best = p;
                    bestD = dist;
                }
            }
        }
        return best;
    }

    /** The spot is where a recorded staircase runs (or its entrance): no station goes there. */
    private boolean stairSpace(ServerLevel level, BlockPos spot) {
        return self.getServer() != null && com.rlclones.clone.Bases.get(self.getServer()).isStairSpace(level.dimension(), spot);
    }

    /** The same with the walls beyond the lanes and the unfinished run: where nothing is to be put if there is another place. */
    private boolean stairSpaceWide(ServerLevel level, BlockPos spot) {
        return self.getServer() != null && com.rlclones.clone.Bases.get(self.getServer()).isStairSpace(level.dimension(), spot, true);
    }

    @Nullable
    private BlockPos niche;

    /**
     * Underground between walls (a tunnel, a staircase): the station is not put down in the passage - a block of the wall is dug out beside us and the
     * station set in the hole, so nobody has to climb over it. True while at it (the dig and the placing take a few ticks). ponytail: the first wall
     * block that is solid, breakable, holds no water or lava behind it; with no tool for it the old way (on the ground) is used.
     */
    private boolean nicheStation(ServerLevel level, BlockPos feet, int slot) {
        if (level.canSeeSky(feet.above()) || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            niche = null;
            return false;
        }
        if (niche != null && !niche.closerThan(feet, 3.0)) {
            niche = null;
        }
        if (niche == null) {
            int walls = 0;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                walls += solidFull(level, feet.relative(d)) ? 1 : 0;
            }
            if (walls < 2) {
                return false; // open ground: the ordinary way
            }
            for (int i = 0; i < 8 && niche == null; i++) { // clear of the stairs and all about them; if there is no such wall (deep in a narrow staircase), just not in the way
                BlockPos wall = feet.relative(Direction.from2DDataValue(i & 3));
                BlockState st = level.getBlockState(wall);
                if (solidFull(level, wall) && !(i < 4 ? stairSpaceWide(level, wall) : bases().isStairLine(level.dimension(), wall)) && !bases().isStairTread(level.dimension(), wall) && st.getDestroySpeed(level, wall) >= 0 && !st.hasBlockEntity() && quietBehind(level, wall)
                        && (!st.requiresCorrectToolForDrops() || Equipment.bestToolSlot(self, st) >= 0
                        || i >= 4 && st.getDestroySpeed(level, wall) <= 3f && !st.is(Tags.Blocks.ORES))) { // (stone by hand: 8 seconds, and the only way to a new pickaxe when the last one broke down here)
                    niche = wall.immutable();
                }
            }
            if (niche == null) {
                return false;
            }
        }
        BlockState st = level.getBlockState(niche);
        if (!st.isAir() && !st.canBeReplaced()) {
            Equipment.select(self, Equipment.bestToolSlot(self, st));
            motor.stop();
            motor.mine(niche);
            return true;
        }
        // (the station is in the hand already: selecting its slot a second time put it back into the bag, and nothing was ever placed)
        motor.lookAt(Vec3.atCenterOf(niche));
        if (motor.placeBlockAt(niche)) {
            placed(niche);
            niche = null;
        }
        return true;
    }

    private com.rlclones.clone.Bases bases() {
        return com.rlclones.clone.Bases.get(self.getServer());
    }

    private static boolean solidFull(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        return st.isSolidRender(level, p) && level.getFluidState(p).isEmpty();
    }

    /** No water or lava touching the block (taking it out would let it run). */
    private static boolean quietBehind(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.values()) {
            if (!level.getFluidState(p.relative(d)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** A crafting table (or furnace) of the same kind already standing within 12 blocks, the nearest, looked for in the world itself, not only in what the clone has seen. */
    @javax.annotation.Nullable
    private BlockPos existingStation(Item item) {
        net.minecraft.world.level.block.Block want = item == Items.CRAFTING_TABLE ? net.minecraft.world.level.block.Blocks.CRAFTING_TABLE
                : item == Items.FURNACE ? net.minecraft.world.level.block.Blocks.FURNACE : null;
        if (want == null) {
            return null;
        }
        ServerLevel level = self.serverLevel();
        BlockPos c = self.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : com.rlclones.ai.util.TerrainSections.positions(level, c.offset(-12, -3, -12), c.offset(12, 3, 12), item == Items.CRAFTING_TABLE ? com.rlclones.ai.util.TerrainSections.Target.TABLE : com.rlclones.ai.util.TerrainSections.Target.FURNACE)) {
            if (level.getBlockState(p).is(want) && reachable(p)) {
                double d = p.distSqr(c);
                if (d < bestD) {
                    bestD = d;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    private void placed(BlockPos spot) {
        perception.noteBlock(spot);
        if (self.level().getBlockState(spot).getBlock() instanceof net.minecraft.world.level.block.AbstractFurnaceBlock && furnaceBusy()) {
            ownFurnace = spot.immutable(); // the second furnace: the next smelt goes there
            furnace = null;
        }
        station = spot;
        stage = 2;
        if (placeOnly) {
            placeOnly = false;
            placeItem = null;
            stage = 0;
            return;
        }
        Equipment.manage(self, true);
    }

    private void walkAndOpen() {
        if (station == null) {
            stage = -1;
            return;
        }
        Perception.BlockKind want = smelting ? Perception.BlockKind.FURNACE : Perception.BlockKind.TABLE;
        if (Perception.classify(self.level().getBlockState(station)) != want) {
            perception.forgetBlock(station);
            if (station.equals(furnace)) {
                furnace = null;
            }
            stage = 0;
            return;
        }
        Vec3 center = Vec3.atCenterOf(station);
        if (self.getEyePosition().distanceTo(center) > Motor.BLOCK_REACH - 0.5) {
            motor.navigate(center, 2.0, false);
            if (motor.stuckCount() > 3) {
                avoidStation(station);
                stage = -1;
            }
            return;
        }
        motor.stop();
        motor.lookAt(center);
        BlockHitResult hit = new BlockHitResult(center.add(0, 0.5, 0), Direction.UP, station, false);
        self.gameMode.useItemOn(self, self.level(), self.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        self.swing(InteractionHand.MAIN_HAND);
        if (smelting ? self.containerMenu instanceof AbstractFurnaceMenu : self.containerMenu instanceof CraftingMenu) {
            stage = 3;
        } else if (timer > 200) {
            stage = -1;
        }
    }

    private void workInUi() {
        motor.stop();
        actions++;
        AbstractContainerMenu menu = self.containerMenu;
        if (smelting) {
            if (menu instanceof AbstractFurnaceMenu) {
                furnaceUi(menu);
            }
            stage = 0;
            return;
        }
        if (menu instanceof AbstractFurnaceMenu) {
            self.closeContainer(); // a furnace screen left open (a smelt broken off): a crafting recipe cannot be laid out in it
            stage = 0;
            return;
        }
        if (recipe == null || !(menu instanceof RecipeBookMenu<?> book)) {
            stage = 0;
            return;
        }
        if (!self.getRecipeBook().contains(recipe)) {
            // A player can always lay out an unknown recipe by hand; the book just saves the clicks.
            self.awardRecipes(List.<Recipe<?>>of(recipe));
        }
        laying = recipe;
        boolean made;
        try {
            made = layOut(menu, book);
        } finally {
            laying = null;
        }
        if (!made) {
            stage = -1; // the bag is full of things that are all needed: something else for a while
            return;
        }
        if (menu instanceof InventoryMenu) {
            stage = 0;
        } else {
            // stay at the table for the next recipe if it also needs the table
            CraftingRecipe next = plan(self);
            if (next != null) {
                recipe = next;
            } else {
                stage = 0;
            }
        }
    }

    /** The recipe being laid out just now: until it is all there nobody has to look through every recipe of the game for each thing put down (CraftingGridMixin). */
    @Nullable
    private CraftingRecipe laying;

    @Nullable
    public CraftingRecipe laying() {
        return laying;
    }

    /** @return false when it lay there finished and there was no room in the bag for it */
    private boolean layOut(AbstractContainerMenu menu, RecipeBookMenu<?> book) {
        book.handlePlacement(false, recipe, self);
        ItemStack result = menu.getSlot(0).getItem().copy();
        boolean laidOut = !result.isEmpty();
        boolean made = !laidOut || take(menu, result.getItem()) || Storage.throwOut(self) && take(menu, result.getItem()); // (soak: the makings of five more eyes, and for 15000 ticks the powder was "made" and had nowhere to go)
        if (laidOut && made) {
            crafted++;
            if (menu instanceof CraftingMenu && station != null) {
                lastTable = station;
            }
            if (self instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null) {
                c.controller().discovery().watchInventory(); // study what was just made
            }
        }
        if (menu instanceof InventoryMenu) {
            clearInventoryGrid();
        }
        return made;
    }

    private boolean take(AbstractContainerMenu menu, Item item) {
        int had = count(self, item);
        menu.clicked(0, 0, ClickType.QUICK_MOVE, self);
        return count(self, item) > had;
    }

    private void furnaceUi(AbstractContainerMenu menu) {
        if (forging) {
            stoke(menu);
            return;
        }
        // 1) take finished output
        if (!menu.getSlot(2).getItem().isEmpty()) {
            menu.clicked(2, 0, ClickType.QUICK_MOVE, self);
            smelted++;
            if (!menu.getSlot(2).getItem().isEmpty()) {
                avoidStation(station); // no room in the bag for it: not over and over
            }
        }
        if (menu.getSlot(1).getItem().isEmpty() && !menu.getSlot(0).getItem().isEmpty() && fuelSlot(self) >= 0) {
            shiftClickInventorySlot(menu, fuelSlot(self)); // a batch cooking with nothing to burn (the fuel ran out): fuel first, whatever else is done
        }
        boolean inputEmpty = menu.getSlot(0).getItem().isEmpty();
        if (!inputEmpty && furnaceItem != null && menu.getSlot(0).getItem().is(furnaceItem) && !menu.getSlot(0).getItem().is(ItemTags.LOGS)) {
            for (int i = 0; i < self.getInventory().items.size(); i++) {
                if (self.getInventory().items.get(i).is(furnaceItem)) {
                    shiftClickInventorySlot(menu, i); // top up the running batch
                }
            }
            // (counted anew: with another clone's batch in it, or a fire that had gone out, it was "ready" and opened again at every tick)
            furnaceReadyAt = self.level().getGameTime() + 200L * menu.getSlot(0).getItem().getCount() + 20;
            topUpAt = self.level().getGameTime() + 200;
            self.closeContainer();
            return;
        }
        // 2) load new input + fuel with shift-clicks from the inventory part of the screen
        if (inputEmpty) {
            List<Integer> todo = smeltables(self);
            if (!todo.isEmpty() && self.getInventory().items.get(todo.get(0)).is(ItemTags.LOGS)) {
                loadSpareLogs(menu, todo.get(0), spareLogs(self));
            } else if (!todo.isEmpty()) {
                shiftClickInventorySlot(menu, todo.get(0));
                int fuel = fuelSlot(self);
                if (fuel >= 0 && menu.getSlot(1).getItem().isEmpty()) {
                    shiftClickInventorySlot(menu, fuel);
                }
            }
        }
        ItemStack input = menu.getSlot(0).getItem();
        if (!input.isEmpty()) {
            furnace = station;
            furnaceItem = input.getItem();
            furnaceReadyAt = self.level().getGameTime() + 200L * input.getCount() + 20;
        } else {
            furnace = null;
        }
        self.closeContainer();
    }

    /**
     * Charcoal from {@code total} spare logs with nothing else to burn: about 3/5 go in as input and the rest as fuel (a log burns 300 ticks, a
     * smelt takes 200: two logs of fuel for three of input). Logs go in one by one (pick the stack up, right-click them in, put the rest back).
     */
    private void loadSpareLogs(AbstractContainerMenu menu, int inventoryIndex, int total) {
        Slot from = null;
        for (Slot slot : menu.slots) {
            if (slot.container == self.getInventory() && slot.getContainerSlot() == inventoryIndex) {
                from = slot;
            }
        }
        if (from == null || total <= 0) {
            return;
        }
        total = Math.min(total, from.getItem().getCount());
        int input = Math.max(1, total * 3 / 5);
        int fuel = Math.max(1, (2 * input + 2) / 3);
        if (input + fuel > from.getItem().getCount()) {
            fuel = from.getItem().getCount() - input;
        }
        if (fuel < 1) {
            return; // not even one log to burn: do not load a furnace that cannot run
        }
        menu.clicked(from.index, 0, ClickType.PICKUP, self);
        for (int i = 0; i < input; i++) {
            menu.clicked(0, 1, ClickType.PICKUP, self);
        }
        for (int i = 0; i < fuel; i++) {
            menu.clicked(1, 1, ClickType.PICKUP, self);
        }
        menu.clicked(from.index, 0, ClickType.PICKUP, self);
        if (!menu.getCarried().isEmpty()) {
            menu.clicked(from.index, 0, ClickType.QUICK_MOVE, self); // the rest of a stack that would not go back
        }
    }

    private void shiftClickInventorySlot(AbstractContainerMenu menu, int inventoryIndex) {
        for (Slot slot : menu.slots) {
            if (slot.container == self.getInventory() && slot.getContainerSlot() == inventoryIndex) {
                menu.clicked(slot.index, 0, ClickType.QUICK_MOVE, self);
                return;
            }
        }
    }

    /** Anything left in the 2x2 grid goes back into the inventory (shift-click each grid slot). */
    private void clearInventoryGrid() {
        InventoryMenu inv = self.inventoryMenu;
        Container grid = inv.getCraftSlots();
        for (int i = 0; i < grid.getContainerSize(); i++) {
            if (!grid.getItem(i).isEmpty()) {
                inv.clicked(InventoryMenu.CRAFT_SLOT_START + i, 0, ClickType.QUICK_MOVE, self);
            }
        }
    }

    public boolean isUsingUi() {
        return stage == 3 || self.containerMenu != self.inventoryMenu;
    }

    public static boolean isStation(Recipe<?> r) {
        return !r.canCraftInDimensions(2, 2);
    }
}
