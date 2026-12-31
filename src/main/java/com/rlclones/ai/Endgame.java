package com.rlclones.ai;

import com.rlclones.Config;

import com.rlclones.clone.Bases;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Past the diamonds (R-56): blaze rods and pearls out of the Nether, the stronghold by thrown eyes, the dragon. What comes next is read from the
 * bag and the dimension alone, every time, so a clone that died or a server that restarted goes on from where it is. Nothing is asked of the
 * world generator: only blocks and creatures in the land loaded around the clone are looked at.
 */
public final class Endgame {
    public enum Stage {NONE, IRON, DIAMONDS, UP, PORTAL, GO_NETHER, FORTRESS, RODS, PEARLS, GO_HOME, STRONGHOLD, FRAMES, GO_END, DRAGON}

    public static final String DRAGON_FLAG = "slew:minecraft:ender_dragon";
    public static final int EYES = 13; // twelve frames less the one or two already filled, and one or two eyes that break on the way

    private final ClonePlayer self;
    private final Motor motor;
    private final Trek trek;
    private Stage stage = Stage.NONE;
    private int stageTicks;
    private long restUntil;
    private long lookedAt = Long.MIN_VALUE / 2;
    public String note = "";

    @Nullable
    private BlockPos spawner;
    @Nullable
    private BlockPos bricks;
    private final Set<Long> seenBricks = new HashSet<>();
    /** The search spreads out leg by leg round the place it began. */
    @Nullable
    private BlockPos roamFrom;
    @Nullable
    private BlockPos roam;
    private int leg;
    private int firstWay = -1;

    public Endgame(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
        this.trek = new Trek(self, motor);
    }

    // ------------------------------------------------------------------ what comes next

    private int count(Item item) {
        return self.getInventory().countItem(item);
    }

    private ServerLevel level() {
        return self.serverLevel();
    }

    private Bases bases() {
        return Bases.get(self.getServer());
    }

    /** In the lava: out of it, before anything else (they stood in it and ate, or tidied away a block, until they were dead). */
    public boolean leavesLava() {
        if (!self.isInLava() && !trek.overLava() || self.fireImmune() || self.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) {
            return false;
        }
        post = null;
        note = "out of the lava";
        self.stopUsingItem();
        trek.leaveLava();
        return true;
    }

    /** Armour, a weapon, a pickaxe, food and blocks enough for the Nether. */
    public boolean ready() {
        return lacks().isEmpty();
    }

    /** Enough for the way to the End; once under way fewer do, as some break and there are frames that have theirs (soak: one with fourteen threw two, and went down for ore with the twelve). */
    private boolean enoughEyes(int eyes) {
        return frame != null ? eyes >= missing : eyes >= EYES || eyes > 0 && (site != null || (lastWay != null || stage == Stage.STRONGHOLD /* (the first one is still in the air) */) && eyes >= 8);
    }

    /** What is still missing for the Nether ("" = nothing). */
    private String lacks() {
        int weapon = Equipment.bestWeaponSlot(self);
        int pick = level().dimension() == Level.NETHER ? 0 : enoughEyes(count(Items.ENDER_EYE)) || bases().endPortal != null ? 1 : 2; // (nothing there or on the way to the End needs iron: soak, they went home 500 blocks for it, and down for ore with fourteen eyes)
        boolean under = stage == Stage.STRONGHOLD || stage == Stage.FRAMES || stage == Stage.GO_END; // (no turning back for a few blocks: soak, they strolled about above the portal for 15000 ticks)
        return Progression.pickLevel(self) < pick ? pick == 2 ? "an iron pickaxe" : "a pickaxe (wood " + Crafting.woodUnits(self) + ", stone " + count(Items.COBBLESTONE) + ")"
                : self.getArmorValue() < 10 ? "armour (" + self.getArmorValue() + ")"
                : weapon < 0 || Equipment.attackDamage(self.getInventory().getItem(weapon)) < 3.7 ? "a weapon" /* (an iron sword counts 3.8) */
                : !under && FoodAid.foodItems(self) < 4 ? "food"
                : !under && blocks() < 32 ? "blocks (" + blocks() + ")" : "";
    }

    /** The last pickaxe is gone, or the good one is all there is. */
    public boolean needsPickaxe() {
        int pick = Progression.pickLevel(self);
        return pick < 1 || pick == 2 && count(Items.DIAMOND) >= 3 || Equipment.wantsStonePickaxe(self);
    }

    private int blocks() {
        int n = 0;
        for (ItemStack s : self.getInventory().items) {
            if (Equipment.isBuildingBlock(self, s)) {
                n += s.getCount();
            }
        }
        return n;
    }

    private boolean canHeal() {
        return self.getFoodData().getFoodLevel() >= 18 || Equipment.bestFoodSlot(self) >= 0 || FoodAid.goodFood(self.getOffhandItem()) /* (where it goes for a fight) */;
    }

    /** Out of what a stay in the Nether lives on: home while it can. */
    private boolean spent() {
        return dry > 4000 || !canHeal() && (self.getFoodData().getFoodLevel() < 14 || self.getHealth() < self.getMaxHealth() * 0.6f) || Progression.pickLevel(self) < 0 && (stage == Stage.GO_HOME /* (to and fro 430 times) */ || !self.controller().crafting().toolsPending());
    }

    public Stage stage() {
        if (self.isCreative() || !com.rlclones.clone.CloneMobs.canUseHands(self) || self.getCloneBrain() == null) {
            return Stage.NONE;
        }
        var dim = level().dimension();
        if (dim == Level.END) {
            return Stage.DRAGON;
        }
        if (self.getCloneBrain().hasFlag(DRAGON_FLAG)) {
            return dim == Level.NETHER ? Stage.GO_HOME : Stage.NONE;
        }
        int eyes = count(Items.ENDER_EYE);
        int powder = powder();
        int pearls = count(Items.ENDER_PEARL);
        if (dim == Level.NETHER) {
            boolean team = teamPowder();
            if (spent() || bases().endPortal != null || !team && !ready() && eyes + powder == 0 && stage != Stage.FORTRESS && stage != Stage.RODS) {
                return Stage.GO_HOME;
            }
            if (eyes + powder < EYES && !team) {
                return spawner != null ? Stage.RODS : Stage.FORTRESS;
            }
            return eyes + Math.min(pearls, powder) < EYES && (team || forest != null && stage != Stage.PEARLS || stageTicks < 24000 && (stage == Stage.PEARLS || restocked)) ? Stage.PEARLS : Stage.GO_HOME; // (the rods are brought home first when no warped forest was seen)
        }
        if (dim != Level.OVERWORLD) {
            return Stage.NONE;
        }
        if (bases().endPortal != null && self.position().closerThan(Vec3.atCenterOf(bases().endPortal), 48)) {
            return Stage.GO_END; // whatever is lacking is a long way off, and there is lava under the portal (soak: it had put in the last eye, had no pickaxe left, went for one and burnt)
        }
        int pick = Progression.pickLevel(self);
        boolean go = (enoughEyes(eyes) || bases().endPortal != null) && ready(); // (no diamonds needed for the rest of it)
        if (pick < 1 && (stage == Stage.IRON || stage == Stage.DIAMONDS) && Crafting.makeable(self, Items.STONE_PICKAXE)) {
            return stage; // (worn out down there: another one of the stone all round, not the long way up)
        }
        if (forging && (stage == Stage.IRON || stage == Stage.DIAMONDS) || cookTicks > 0 && (digging(stage) || stage == Stage.GO_NETHER)) {
            return stage; // (what is in the furnaces is lacking in the bag: up it went for stone, 32 pieces of iron and nothing on)
        }
        Stage dig = go ? Stage.NONE : pick == 2 && count(Items.DIAMOND) < 3 && (self.getArmorValue() >= 10 || Progression.ironShort(self) == 0) /* (the armour first: with nothing on they do not live to see the diamonds) */ ? Stage.DIAMONDS
                : pick == 1 && (count(Items.IRON_INGOT) < 3 || Crafting.makeable(self, Items.IRON_PICKAXE)) || pick >= 2 && ironShort() > 0 ? Stage.IRON : pick >= 3 && noPortal() ? Stage.PORTAL : Stage.NONE;
        digNext = dig != Stage.NONE;
        if (dig != Stage.NONE && Config.get(Config.ALLOW_BLOCK_BREAKING, true) && (stage == dig && !lastPickaxe() && !self.controller().hungryNoFood() /* (soak: 60000 ticks on two hearts down there: too hungry to dig on, and not on its way up) */ || (stage == Stage.IRON || stage == Stage.DIAMONDS) && !spentForDig() || lacksForDig().isEmpty())) {
            return dig; // (with the iron pickaxe made down there straight on to the diamonds, and to the lava)
        }
        if ((stage == Stage.IRON || stage == Stage.DIAMONDS || stage == Stage.PORTAL || stage == Stage.UP || delved && dig != Stage.NONE /* (strolled back into a cave: soak, starved there in 17000 ticks, full of plans to go down) */) && depth() > (stage == Stage.UP ? 1 : 6) /* (out in the open: soak, left in a cave six below the grass, no pickaxe and no way on, for 30000 ticks) */ && Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return Stage.UP; // what is lacking is up there; and the shaft we came down by is no staircase
        }
        if (self.controller().hungryNoFood() && depth() > (stage == Stage.UP ? 1 : 6) && !self.controller().foodAid().helpComes(self.level().getGameTime()) && Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return Stage.UP; // nothing to eat down here, stairs or no stairs (soak: starving in a cave under a lake for 60000 ticks)
        }
        if (dig != Stage.NONE) {
            return Stage.NONE;
        }
        if (delved && pick < 0 && (eyes == 0 || depth() < 6) /* (down at a stronghold it goes on by hand) */ && Crafting.pickaxeUpgrade(self) == null && woodAway()) {
            return Stage.UP;
        }
        if (bases().endPortal != null) {
            return ready() && Motor.horizontalDistance(self.position(), Vec3.atCenterOf(bases().endPortal)) < 3000 ? Stage.GO_END : Stage.NONE;
        }
        if (frame != null && eyes >= missing && Motor.horizontalDistance(self.position(), Vec3.atCenterOf(frame)) < 100) {
            return Stage.FRAMES; // with bare hands if need be (soak: the last pickaxe broke right above them, no wood, and it strolled about for 18000 ticks)
        }
        boolean wood = Crafting.woodUnits(self) >= woodWanted();
        if (eyes > 0 && depth() < 6 && (pick < 0 || (pick < 1 || !wood) && stage != Stage.STRONGHOLD && stage != Stage.FRAMES)) {
            return Stage.NONE; // a pickaxe first, and the wood for more: 1600 blocks, and forty of rock at the end (soak: dug by hand, 170 ticks a block)
        }
        if (frame != null && eyes >= missing) {
            return Stage.FRAMES;
        }
        if (enoughEyes(eyes)) {
            return Stage.STRONGHOLD;
        }
        if (eyes + Math.min(powder, pearls) >= EYES) {
            return Stage.NONE; // to be crafted
        }
        return ready() && wood && self.getHealth() >= self.getMaxHealth() * 0.8f && bases().nearestPortal(Level.OVERWORLD, self.position(), 800) != null ? Stage.GO_NETHER : Stage.NONE;
    }

    /** To set out with: a table and three pickaxes, for the 1600 blocks to a stronghold two more. */
    private int woodWanted() {
        return count(Items.ENDER_EYE) > 0 ? 24 : 12;
    }

    /** Nothing but food keeps it from going down for iron. */
    public boolean shortOfFood() {
        return stage == Stage.NONE && digNext && lacksForDig().equals("food");
    }

    /** The eyes in the bag, and not the wood to set out with. */
    public boolean shortOfWood() {
        return stage == Stage.NONE && (count(Items.ENDER_EYE) > 0 && Crafting.woodUnits(self) < woodWanted() || digNext && Crafting.woodUnits(self) < DIG_WOOD);
    }

    /** Taken down for a long dig, if there are trees about: four times in five it came up again for the wood of the next pickaxe, ten minutes there and back. */
    private static final int DIG_WOOD = 32;
    /** It would be down there, if it had all it takes. */
    private boolean digNext;

    private int powder() {
        return count(Items.BLAZE_POWDER) + 2 * count(Items.BLAZE_ROD);
    }

    private boolean team;
    private long teamAt = Long.MIN_VALUE / 2;

    /** Blaze powder for all the eyes, and some to lose, among those out here with us: one makes the eyes for all, so not each needs seven rods (sixteen hunters, a hundred and twelve). */
    private boolean teamPowder() {
        long now = level().getGameTime();
        if (now - teamAt >= 100) {
            teamAt = now;
            int all = 0;
            for (ClonePlayer c : party()) {
                Endgame other = c.controller().endgame();
                if (other == this || other.stage == Stage.FORTRESS || other.stage == Stage.RODS || other.stage == Stage.PEARLS) {
                    all += other.count(Items.ENDER_EYE) + other.powder();
                }
            }
            team = all >= (team ? EYES : EYES + 6);
        }
        return team;
    }

    /** The clones on this hunt: all have to see the same ones. */
    private List<ClonePlayer> party() {
        List<ClonePlayer> all = new ArrayList<>();
        for (var p : level().players()) {
            if (p == self || p instanceof ClonePlayer c && c.isAlive() && c.controller() != null && !ClonePlayer.playersFight() && c.distanceToSqr(self) < 512 * 512) {
                all.add((ClonePlayer) p);
            }
        }
        return all;
    }

    public boolean hasWork(long now) {
        return now >= restUntil && stage() != Stage.NONE;
    }

    /** Down for diamonds: once begun nothing of the rest (the furnace, the chest, the trees) calls it back up. */
    public boolean digs() {
        Stage s = stage();
        return s == Stage.IRON || s == Stage.DIAMONDS || s == Stage.PORTAL || s == Stage.UP;
    }

    /** A pickaxe is to be made before going on; asked for now and then, not again and again when it comes to nothing. */
    public boolean toCraft(long now) {
        if (now < craftRest || holdsGround() || !needsPickaxe() || !self.controller().crafting().toolsPending()) {
            return false;
        }
        craftRest = now + (Progression.pickLevel(self) < 1 ? 100 : 600);
        return true;
    }

    /** Counted out for the dragon: not to be given away as samples. */
    static final Set<Item> PRECIOUS = Set.of(Items.BLAZE_ROD, Items.BLAZE_POWDER, Items.ENDER_PEARL, Items.ENDER_EYE, Items.DIAMOND);
    private long craftRest;
    private long craftAt;
    /** Home once with the rods: the next trip is for the pearls. */
    private boolean restocked;

    public boolean staysInNether() {
        Stage s = stage();
        return s == Stage.FORTRESS || s == Stage.RODS || s == Stage.PEARLS;
    }

    public void begin() {
        stageTicks = 0;
    }

    public void onDimensionChanged() {
        restUntil = 0; // (whatever did not work over there)
        restocked = level().dimension() == Level.OVERWORLD ? count(Items.BLAZE_ROD) + count(Items.BLAZE_POWDER) > 0 : restocked;
        dry = 0;
        trek.reset();
        spawner = null;
        nest = null;
        bricks = null;
        roam = null;
        roamFrom = null;
        leg = 0;
        eye = null;
        way = null;
        lookedAt = Long.MIN_VALUE / 2;
    }

    public String trekPath() {
        return trek.path();
    }

    public String report() {
        String lacks = lacks();
        EnderDragon d = stage == Stage.DRAGON ? nearest(new ArrayList<EnderDragon>(level().getDragons())) : null;
        if (d != null) {
            lacks = "dragon " + (int) d.getHealth() + " " + d.getPhaseManager().getCurrentPhase().getPhase() + " crystals " + level().getEntitiesOfClass(EndCrystal.class, new AABB(-64, 0, -64, 64, 200, 64)).size()
                    + " arrows " + count(Items.ARROW);
        }
        return stage + " " + note + (lacks.isEmpty() ? "" : " lacks " + lacks) + (stage == Stage.NONE ? " (pick " + Progression.pickLevel(self) + ", to go down: " + lacksForDig() + ")" : "") + " | " + trek.debug + " | " + trek.trouble + " | " + trek.state();
    }

    /** @return false when there is nothing (more) to do for now */
    public boolean tick(long now) {
        Stage s = stage();
        if (s != stage) {
            com.rlclones.RLClones.LOGGER.info("QUEST {} {} -> {} at {} eyes={} rods={} pearls={}", self.getGameProfile().getName(), stage, s, self.blockPosition().toShortString(),
                    count(Items.ENDER_EYE), count(Items.BLAZE_ROD), count(Items.ENDER_PEARL));
            stage = s;
            delved |= s == Stage.IRON || s == Stage.DIAMONDS || s == Stage.PORTAL;
            stageTicks = 0;
            craftAt = now + 100;
            trek.reset();
        }
        stageTicks++;
        if (now >= craftAt && self.onGround() && !holdsGround()) { // (by the clock: digging by hand there is one tick of thought to a block, and a hundred of them took an hour)
            craftAt = now + 100; // (not "every hundredth tick": who hops along is in the air just then, time and again)
            if (now >= craftRest && needsPickaxe() && self.controller().crafting().toolsPending() || self.controller().crafting().eyesPending()) {
                return false; // a pickaxe (or the eyes) first (see drive())
            }
        }
        if (stageTicks % 400 == 0) {
            stubborn.clear();
        }
        if (self.isUnderWater() && self.getAirSupply() < 100 && level().dimension() == Level.OVERWORLD) {
            note = "comes up for air"; // (the motor knows the way; soak: one dug for coal down there until it was drowned)
            trek.reset();
            motor.stop();
            return true;
        }
        if (leavesLava()) {
            return true;
        }
        if (stageTicks % 200 == 0 && !digging(s)) {
            tidyBag();
        }
        if (underWay() && s != Stage.PEARLS /* (see there) */ && s != Stage.DRAGON && !covered && !(s == Stage.RODS && fort(self.position())) && fendsOff()) {
            return true;
        }
        if (!holdsGround() && self.onGround() && (self.getHealth() < self.getMaxHealth() * 0.75f || level().dimension() == Level.NETHER && self.getFoodData().getFoodLevel() < 14 /* (soak: 9000 ticks there on 7, and at the spawner nothing to heal with) */) && FoodAid.foodItems(self) > 0
                && Senses.threats(self.controller().perception(), self, now, 12).isEmpty() && eat()) {
            note = "a bite, for the wounds";
            motor.stop();
            return true;
        }
        if ((digging(s) || s == Stage.GO_NETHER) && level().dimension() == Level.OVERWORLD && !forging && self.onGround() && cooks(now, false)) {
            return true;
        }
        if (level().dimension() == Level.NETHER && strikesBack()) {
            return true;
        }
        if (level().dimension() == Level.NETHER && !holdsGround() && moreBlocks()) {
            return true;
        }
        if (needsCover()) {
            return coverTick(now);
        }
        if (nightOut()) {
            return holeTick(now);
        }
        if (passesBy() && self.onGround() && ward()) {
            return true;
        }
        if (trek.onEdge() && post == null) {
            var foe = nearest(level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, self.getBoundingBox().inflate(10, 3, 10), e -> e.isAlive() && e.getTarget() == self && !(e instanceof net.minecraft.world.entity.FlyingMob)));
            Direction to = foe == null ? null : Direction.getNearest(foe.getX() - self.getX(), 0, foe.getZ() - self.getZ());
            BlockPos behind = foe == null || to == trek.heading() ? null : self.blockPosition().relative(to);
            if (behind != null && foe.distanceTo(self) > 2 && blocks() >= 8) { // it comes after us along the bridge: a wall across it
                for (BlockPos p : new BlockPos[]{behind, behind.above()}) {
                    if (level().getBlockState(p).canBeReplaced() && stubborn.merge(p, 1, Integer::sum) < 12) {
                        note = "walls the bridge off behind";
                        motor.stop();
                        motor.sneak(true);
                        Equipment.select(self, Equipment.pillarBlockSlot(self));
                        motor.placeBlockAt(p);
                        return true;
                    }
                }
            }
            if (foe != null && motor.withinReach(foe)) {
                motor.sneak(true);
                return strike(foe);
            }
        }
        return switch (s) {
            case NONE -> false;
            case IRON, DIAMONDS -> digTick(now, s == Stage.DIAMONDS);
            case UP -> upTick(now);
            case PORTAL -> makePortalTick(now);
            case GO_NETHER, GO_HOME -> portalTick(now);
            case FORTRESS -> fortressTick(now);
            case RODS -> rodsTick(now);
            case PEARLS -> huntEndermen(now);
            case STRONGHOLD -> searchTick(now);
            case FRAMES -> framesTick();
            case GO_END -> endPortalTick(now);
            case DRAGON -> dragonTick(now);
        };
    }

    /** Nothing gets on: something else for a while. */
    private boolean rest(long now, int ticks, String why) {
        note = "rests: " + why;
        restUntil = now + (level().dimension() == Level.OVERWORLD ? ticks : Math.min(ticks, 60)); // (nothing else to be done out there)
        trek.reset();
        return false;
    }

    // ------------------------------------------------------------------ down for diamonds

    private static final int DIAMOND_FEET = -53; // two above the lava that fills the caves down there
    private static final int IRON_FEET = 15; // where there is most of it
    @Nullable
    private Direction heading;
    @Nullable
    private BlockPos dig;

    /** Three pieces of iron in hand, or in the furnace: the pickaxe is made of them where we stand. */
    private boolean forging;
    private int forgeTicks;
    private long forgeAfter;

    /** Nothing left to go on with, down there. */
    /** What there is to eat down there; rotten flesh counts half (a third of the bags held some, up to fifteen pieces). */
    private int meals() {
        return FoodAid.foodItems(self) + count(Items.ROTTEN_FLESH) / 2;
    }

    /** What is left of the pickaxes is just enough for the way up (soak: two thirds of all the climbing was done by hand, 200 ticks a block and 60 blocks and more). */
    private boolean lastPickaxe() {
        int uses = 131 * (Crafting.woodUnits(self) + count(Items.STICK) / 2);
        for (ItemStack s : self.getInventory().items) {
            uses += s.getItem() instanceof net.minecraft.world.item.PickaxeItem ? s.getMaxDamage() - s.getDamageValue() : 0;
        }
        return uses < 300 && uses < depth() * 2 + 20;
    }

    private boolean spentForDig() {
        return meals() == 0 || blocks() < 16 || Crafting.woodUnits(self) + count(Items.STICK) / 2 < 2;
    }

    /** How far below the open: under the edge of a cliff it is out already, with one hole in the roof (a shaft of its own) it is not. */
    public double depth() {
        int least = surface(0, 0);
        int next = Integer.MAX_VALUE;
        int lowest = Integer.MAX_VALUE;
        if (least - self.getY() > 1) {
            for (int i = 0; i < 9; i++) {
                int h = i == 4 ? Integer.MAX_VALUE : surface(i % 3 * 3 - 3, i / 3 * 3 - 3);
                next = Math.min(next, Math.max(h, lowest));
                lowest = Math.min(lowest, h);
            }
        }
        return next - self.getY() <= 2 && level().getBrightness(net.minecraft.world.level.LightLayer.SKY, self.blockPosition()) > 0 /* (not walled in by the rock of a steep slope) */ ? 0 : least - self.getY(); // (in a cave behind a steep slope it is as deep as the rock over its head)
    }

    private int surface(int dx, int dz) {
        return level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, self.getBlockX() + dx, self.getBlockZ() + dz);
    }

    /** Where it last felled a tree: there are others about. */
    private BlockPos trees;
    private boolean below;
    /** Has been down for ore: who has not may live down there, and has the stairs. */
    private boolean delved;

    void felled(BlockPos at) {
        if (level().dimension() == Level.OVERWORLD) {
            trees = at.immutable();
        }
    }

    /** No tree in sight, and it is under the ground or knows where some are (soak: in full iron, no pickaxe, 30000 ticks about in the sea). */
    private boolean woodAway() {
        if (Senses.hasKnownResource(self.controller().perception(), self, Perception.BlockKind.LOG, 32)) {
            return false;
        }
        if (trees != null && Motor.horizontalDistance(self.position(), Vec3.atCenterOf(trees)) < 20) {
            trees = null; // none left here
        }
        return trees != null || depth() > (stage == Stage.UP ? 1 : 6) && Config.get(Config.ALLOW_BLOCK_BREAKING, true);
    }

    /** Where to come up near {@code at}: the nearest column with no water on top (nothing is dug under a pond). */
    public BlockPos dryLand(BlockPos at) {
        BlockPos best = column(at, false);
        return best == null ? level().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at) : best;
    }

    @Nullable
    private BlockPos column(BlockPos at, boolean wet) {
        BlockPos best = null;
        for (int dx = -64; dx <= 64; dx += 4) {
            for (int dz = -64; dz <= 64; dz += 4) {
                BlockPos p = at.offset(dx, 0, dz);
                if ((best == null || p.distSqr(at) < best.atY(at.getY()).distSqr(at)) && level().hasChunkAt(p)) {
                    BlockPos top = level().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p);
                    var fluid = level().getFluidState(top.below());
                    best = (wet ? fluid.is(net.minecraft.tags.FluidTags.WATER) && fluid.isSource() : fluid.isEmpty()) ? top : best;
                }
            }
        }
        return best;
    }

    /** Up to the open sky, straight through the rock; and on to the trees, if it is for the wood of a pickaxe. */
    private boolean upTick(long now) {
        double under = depth();
        below = under > 1 && (below || trees == null || stageTicks <= 1); // (once out in the open the way to the trees may lead through a cave)
        if (!below && (trees != null || under <= 1)) {
            note = "to the trees";
            if (trees != null && trek.to(trees, 12) == Trek.Status.FAILED) {
                trees = null;
            }
            return trees != null;
        }
        return climb(now, lacksForDig());
    }

    private boolean climb(long now, String what) {
        if (dig == null || dig.getY() < self.getY()) {
            dig = dryLand(self.blockPosition());
        }
        note = "up to " + dig.toShortString() + " for " + what;
        Trek.Status st = trek.to(dig, 1);
        if (st == Trek.Status.ARRIVED) {
            dig = null; // (the end of the tunnel it dug before this: soak, one stood there for 20000 ticks with fourteen eyes)
        }
        if (st == Trek.Status.FAILED) {
            dig = dryLand(dig.relative(Direction.Plane.HORIZONTAL.getRandomDirection(self.getRandom()), 12));
            trek.reset();
            return ++turns % 5 != 0 || rest(now, 600, "no way up");
        }
        return true;
    }

    // ------------------------------------------------------------------ a portal of its own

    /** Water it has been in, up there. */
    private BlockPos pond;
    private int pondTicks;
    private boolean toPond;
    private boolean upForWater;
    private long pondAfter;
    private boolean making;
    private BlockPos spot;
    private int places;
    private BlockPos gravel;
    private long gravelAt;
    private long lavaAt;
    private BlockPos shore;
    private int shoreTicks;
    private int gravelTicks;
    private long leftAt;

    /** Once a second, whatever it is doing. */
    void remember() {
        if (self.isInWater() && self.getY() > 50 && level().dimension() == Level.OVERWORLD) {
            pond = self.blockPosition();
        }
    }

    private static boolean digging(Stage s) {
        return s == Stage.IRON || s == Stage.DIAMONDS || s == Stage.PORTAL || s == Stage.UP;
    }

    private boolean noPortal() {
        return Config.get(Config.ALLOW_BLOCK_PLACING, true) && Config.get(Config.ALLOW_BLOCK_BREAKING, true) && bases().nearestPortal(Level.OVERWORLD, self.position(), 800) == null;
    }

    /** Iron for a bucket and a lighter, if a portal is to be made. */
    private int kitIron() {
        return level().dimension() != Level.OVERWORLD || !noPortal() ? 0 : (Crafting.hasBucket(self) ? 0 : 3) + (count(Items.FLINT_AND_STEEL) > 0 ? 0 : 1);
    }

    private int ironShort() {
        return Math.max(0, Progression.ironShort(self) + Math.max(0, kitIron() - Math.max(0, count(Items.IRON_INGOT) + count(Items.RAW_IRON) - Progression.ironNeed(self))));
    }

    /** What the iron goes into once the armour is on: the bucket and the lighter for a portal. */
    Item portalKit() {
        return kitIron() == 0 ? null : !Crafting.hasBucket(self) ? Items.BUCKET : count(Items.FLINT) > 0 && count(Items.FLINT_AND_STEEL) == 0 ? Items.FLINT_AND_STEEL : null;
    }

    /** None known: water into the bucket, down to the lava, ten pieces of obsidian, a flint, and the frame put up and lit in the open (soak: nine of thirty-two had the diamond pickaxe, and there it ended). */
    private boolean makePortalTick(long now) {
        Portals portals = self.controller().portals();
        if (making) {
            Portals.Status st = portals.tick();
            note = "portal: " + portals.debug;
            making = st == Portals.Status.WORKING;
            if (!making) {
                trek.reset();
            }
            return true;
        }
        if (portals.canBuild()) {
            if (depth() > (spot == null ? 1 : 6)) { // (once out, the way to the place may lead under a cliff)
                spot = null;
                return climb(now, "the portal");
            }
            if (portals.frame() != null) {
                spot = portals.frame().offset(1, 0, -2);
            } else if (spot == null) {
                spot = dryLand(self.blockPosition().relative(Direction.Plane.HORIZONTAL.getRandomDirection(self.getRandom()), 10 + 12 * (places++ % 6)) /* (further off every time: on an islet the nearest dry land is the islet) */);
            }
            note = "looks for a place for the portal";
            if (trek.to(spot, 2) != Trek.Status.WORKING) {
                spot = null;
                making = true;
                portals.begin();
            }
            return true;
        }
        if (count(Items.OBSIDIAN) < 10) {
            if (forging || !Crafting.hasBucket(self)) {
                return digTick(now, true); // the bucket first (soak: 40000 ticks in a pond with thirty pieces of iron and none)
            }
            if (count(Items.WATER_BUCKET) == 0) {
                return waterTick(now);
            }
            if (shore == null && self.onGround() && now >= lavaAt) { // (kept to: seen from one step and not from the next it went to and fro between the two for 34000 ticks)
                lavaAt = now + 40;
                shore = portals.pourStand();
                shoreTicks = 0;
            }
            if (shore != null) {
                note = "to the lava, to pour the water from " + shore.toShortString();
                Trek.Status st = trek.to(shore, 0.8);
                if (st == Trek.Status.ARRIVED) {
                    making = true;
                    portals.begin();
                    shore = null;
                } else if (st == Trek.Status.FAILED || ++shoreTicks > 2400) {
                    lavaAt = now + 1200; // (on with the tunnel, to another lake)
                    shore = null;
                }
                return true;
            }
        }
        return digTick(now, true);
    }

    /** Up and to the water it knows; there the bucket fills by itself (see Consumables). */
    private boolean waterTick(long now) {
        BlockPos left = self.controller().portals().waterLeft();
        if (left != null && now >= leftAt) {
            note = "back for the water at " + left.toShortString();
            Trek.Status st = trek.to(left, 1.5);
            if (st != Trek.Status.WORKING) {
                leftAt = now + 2400;
                if (st == Trek.Status.ARRIVED) {
                    making = true;
                    self.controller().portals().scoop();
                }
            }
            return true;
        }
        toPond &= pond != null;
        if (!toPond) { // (once on the way, up or to the pond, it goes on with that: soak, 40000 ticks to and fro between the two, a new plan with every hop)
            if (depth() > (upForWater ? 1 : 6) && !self.isInWater()) {
                boolean goes = climb(now, "water");
                upForWater = dig != null;
                return goes;
            }
            upForWater = false;
        }
        if (pond == null && now >= pondAfter) {
            pond = column(self.blockPosition(), true);
        }
        if (pond == null) { // on over the land until there is some (soak: one with the diamond pickaxe strolled about for 25000 ticks)
            if (dig == null) {
                heading = heading == null ? Direction.Plane.HORIZONTAL.getRandomDirection(self.getRandom()) : heading;
                dig = dryLand(self.blockPosition().relative(heading, 48));
            }
            note = "looks for water, to " + dig.toShortString();
            Trek.Status st = trek.to(dig, 4);
            if (st != Trek.Status.WORKING) {
                dig = null;
                heading = st == Trek.Status.ARRIVED ? heading : null;
                trek.reset();
            }
            return true;
        }
        toPond = true;
        note = "to the water at " + pond.toShortString();
        if (Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(pond)) < 5 && ++pondTicks % 10 == 0 && !self.controller().consumables().emptiesLava() && self.controller().consumables().fillsBucket()) {
            toPond = false;
            return true; // (not left to the chores: soak, 25000 ticks in the middle of a pond, there was always a sapling to be planted first)
        }
        if (pondTicks > 600) {
            pondTicks = 0;
            pond = null;
            pondAfter = now + 1200; // to another one
            return true;
        }
        if (trek.to(pond, 1.5) != Trek.Status.WORKING && !self.isInWater()) {
            pond = null;
        }
        return true;
    }

    /** Gravel to dig for a flint: some near, or what is in the bag put down again. */
    private BlockPos gravel(long now) {
        if (Progression.pickLevel(self) < 2 /* (the iron first) */ || kitIron() == 0 || count(Items.FLINT) + count(Items.FLINT_AND_STEEL) > 0) {
            return null;
        }
        if (gravel != null && !lostOres.contains(gravel.asLong()) && level().getBlockState(gravel).is(Blocks.GRAVEL)) {
            return gravel;
        }
        gravel = null;
        if (now < gravelAt || !self.onGround()) {
            return null;
        }
        gravelAt = now + 20;
        BlockPos feet = self.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-6, 0, -6), feet.offset(6, 3, 6))) {
            if (level().getBlockState(p).is(Blocks.GRAVEL) && !lostOres.contains(p.asLong()) && (gravel == null || p.distSqr(feet) < gravel.distSqr(feet))
                    && BlockPos.betweenClosedStream(p.offset(-2, -3, -2), p.offset(2, 1, 2)).allMatch(q -> level().getFluidState(q).isEmpty()) /* (the rest of it comes down with us on it) */) {
                gravel = p.immutable();
            }
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = feet.relative(d);
            if (gravel == null && count(Items.GRAVEL) > 0 && level().getBlockState(p).canBeReplaced() && level().getBlockState(p.below()).blocksMotion()) {
                Equipment.select(self, self.getInventory().findSlotMatchingItem(new ItemStack(Items.GRAVEL)));
                gravel = motor.placeBlockAt(p) ? p : null;
                lostOres.remove(p.asLong());
            }
        }
        return gravel;
    }

    /** What is still missing for the way down ("" = nothing): food, blocks, and the wood for the pickaxes that wear out on the way. */
    private String lacksForDig() {
        int planks = 0;
        for (ItemStack s : self.getInventory().items) {
            planks += s.is(net.minecraft.tags.ItemTags.LOGS) ? 4 * s.getCount() : s.is(net.minecraft.tags.ItemTags.PLANKS) ? s.getCount() : 0;
        }
        return self.getHealth() < self.getMaxHealth() * 0.8f ? "health" : meals() == 0 || meals() + Math.max(0, self.getFoodData().getFoodLevel() - 8) / 5 < 3 /* (a full stomach lasts for 20000 ticks of digging; three pieces in the bag as well was what
                three in ten of them were waiting for up there at any time) */ ? "food" : blocks() < 16 ? "blocks" : planks < 12 || planks < DIG_WOOD && depth() < 6 && Senses.hasKnownResource(self.controller().perception(), self, Perception.BlockKind.LOG, 32) ? "wood" : "";
    }

    /** Down in one go, then a tunnel straight on; what is looked for is dug out wherever it is in sight, iron and coal also when they lie by the way. */
    private boolean digTick(long now, boolean gems) {
        if (stageTicks % 200 == 0) {
            self.controller().stairs().dropJunk();
        }
        int iron = count(Items.RAW_IRON) + count(Items.IRON_INGOT);
        boolean wear = Progression.pickLevel(self) >= 2; // (soak: 57 pieces of iron in the bag and not a piece of armour on, there was never a time to make it)
        if (forging || self.onGround() && (wear ? now >= forgeAfter && iron >= Math.min(12, Progression.ironNeed(self) + kitIron()) && self.controller().crafting().toForge() != null
                : !gems && Progression.pickLevel(self) == 1 && iron >= (self.controller().crafting().toForge() == Items.SHIELD ? 1 : 3))) {
            note = "makes the iron " + (wear ? "armour: " : "pickaxe: ") + self.controller().crafting().smeltTrace();
            if (forging && !self.onGround() && !self.isInWater()) {
                return true; // (lands first)
            }
            forging = self.onGround() && ++forgeTicks < (wear ? 8000 : 4000) && self.controller().crafting().forgeTick();
            if (forging) {
                return true;
            }
            if (wear) {
                forgeTicks = 0;
                forgeAfter = now + 2400;
            } else if (forgeTicks >= 4000) {
                forgeTicks = 0;
                return rest(now, 1200, "no iron pickaxe comes of it");
            }
        }
        ItemEntity gem = nearest(level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(8, 4, 8),
                e -> e.isAlive() && !outOfReach.contains(e.getUUID()) && (e.getItem().is(Items.DIAMOND) || e.getItem().is(Items.RAW_IRON) || e.getItem().is(Items.RAW_GOLD) || e.getItem().is(Items.COAL)) && !Senses.byLava(e)));
        if (gem != null) {
            note = "picks up " + gem.getItem().getItem();
            gemTicks = gem.getUUID().equals(gemId) ? gemTicks + 1 : 0;
            gemId = gem.getUUID();
            var bag = self.getInventory();
            if (gemTicks > 400 || gem.distanceTo(self) < 3 && bag.getFreeSlot() < 0 && bag.getSlotWithRemainingSpace(gem.getItem()) < 0 && !Storage.throwOut(self)) {
                outOfReach.add(gemId); // (soak: 20000 ticks by a piece of raw iron that did not go into the full bag, with thirteen eyes in it)
                return true;
            }
            if (trek.to(gem.blockPosition(), 1) != Trek.Status.FAILED) {
                return true;
            }
        }
        Vec3 eye = self.getEyePosition();
        BlockPos flint = gravel(now);
        if (flint != null && ++gravelTicks > 2400) { // (in a hill of it there is always another one)
            gravelTicks = 0;
            gravelAt = now + 6000;
            gravel = null;
            flint = null;
        }
        // (the one in hand is kept to: some count only from five blocks, and a step this way and a step that way between two of them, planned anew every tick, went on for 33000 ticks)
        boolean kept = vein != null && !lostOres.contains(vein.asLong()) && vein.closerThan(self.blockPosition(), 20) && Perception.classify(level().getBlockState(vein)) == Perception.BlockKind.ORE
                && Equipment.canHarvest(self, level().getBlockState(vein));
        BlockPos ore = flint != null ? flint : kept ? vein : Senses.nearestBlock(self.controller().perception(), self, Perception.BlockKind.ORE, 16, p -> {
            BlockState st = level().getBlockState(p);
            return !lostOres.contains(p.asLong()) && Equipment.canHarvest(self, st) && (st.is(net.minecraftforge.common.Tags.Blocks.ORES_DIAMOND) || Direction.stream().allMatch(d -> level().getFluidState(p.relative(d)).isEmpty()))
                    && (st.is(net.minecraftforge.common.Tags.Blocks.ORES_DIAMOND) || st.is(net.minecraftforge.common.Tags.Blocks.ORES_IRON) && (!gems || Vec3.atCenterOf(p).distanceTo(eye) < 5)
                    || st.is(net.minecraftforge.common.Tags.Blocks.ORES_GOLD) && Vec3.atCenterOf(p).distanceTo(eye) < 5 && count(Items.RAW_GOLD) + count(Items.GOLD_INGOT) < 4 && !Crafting.hasGoldenBoots(self)
                    || st.is(net.minecraftforge.common.Tags.Blocks.ORES_COAL) && count(Items.COAL) < 16 && (count(Items.COAL) == 0 || Vec3.atCenterOf(p).distanceTo(eye) < 5));
        });
        if (ore != null) {
            note = "digs " + level().getBlockState(ore).getBlock().getDescriptionId() + " at " + ore.toShortString() + (oreTicks < 200 ? "" : " (" + oreTicks + " " + hidden + " " + motor.mineDebug() + ")");
            if (!ore.equals(vein)) {
                vein = ore.immutable();
                hidden = 0;
                oreTicks = 0;
            }
            if (ore.equals(self.blockPosition().below()) && motor.dropBelow(ore) > 3) {
                lostOres.add(ore.asLong()); // the floor it stands on, over a cave (soak: 48 blocks down with a piece of coal). ponytail: left there, from beside it could be had
                return true;
            }
            boolean near = Vec3.atCenterOf(ore).distanceTo(eye) < 4.2 && self.onGround() && hidden < 10;
            Trek.Status way = near ? Trek.Status.ARRIVED : trek.to(ore, hidden < 10 ? 3 : 0.5); // (right into it: from round the corner it is out of sight at one and a half too, and 1200 ticks were spent there on it)
            if (way == Trek.Status.ARRIVED) {
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(ore)));
                motor.mine(ore);
                if (motor.mineDebug().startsWith("aim")) {
                    hidden++; // rock in front of it: right up to it
                } else if (motor.mineDebug().startsWith("stair tread")) {
                    lostOres.add(ore.asLong()); // somebody's staircase
                    return true;
                }
            }
            if (way != Trek.Status.FAILED && ++oreTicks < 1200) {
                return true;
            }
            lostOres.add(ore.asLong());
        }
        if (heading == null) {
            heading = Direction.Plane.HORIZONTAL.getRandomDirection(self.getRandom());
        }
        int level = gems ? DIAMOND_FEET : IRON_FEET;
        if (dig == null || dig.getY() != level) {
            dig = self.blockPosition().relative(heading, Math.abs(self.getY() - level) > 4 ? 24 : 48).atY(level);
        }
        note = "digs " + heading + " to " + dig.toShortString();
        Trek.Status st = trek.to(dig, 2);
        if (st != Trek.Status.WORKING) {
            dig = null;
            if (st == Trek.Status.FAILED) {
                heading = heading.getClockWise();
                trek.reset();
                return ++turns % 5 != 0 || rest(now, 1200, "no way down");
            }
        }
        return true;
    }

    private int gemTicks;
    @Nullable
    private java.util.UUID gemId;
    private final Set<java.util.UUID> outOfReach = new HashSet<>();
    private int turns;
    /** The ore being dug, how often another block was in front of it, and the ticks spent on it. */
    @Nullable
    private BlockPos vein;
    private int hidden;
    private int oreTicks;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet lostOres = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    // ------------------------------------------------------------------ through the portal

    private boolean portalTick(long now) {
        if (level().dimension() == Level.NETHER && now - lookedAt >= 200) {
            lookRound(now); // (a warped forest on the way home is not passed by)
        }
        var p = bases().nearestPortal(level().dimension(), self.position(), 800);
        if (p == null) {
            return rest(now, 1200, "no portal known");
        }
        note = "to the portal " + p.pos().toShortString();
        double far = self.position().distanceTo(Vec3.atBottomCenterOf(p.pos()));
        if (far < 16 && !level().getBlockState(p.pos()).is(Blocks.NETHER_PORTAL)) {
            bases().forgetPortal(p);
            return true;
        }
        if (level().getBlockState(self.blockPosition()).is(Blocks.NETHER_PORTAL)) {
            motor.stop(); // standing in the purple: the trip starts in a few seconds
            return true;
        }
        return trek.to(p.pos(), 0.5) != Trek.Status.FAILED || rest(now, 600, "no way into the portal"); // (all the way by the same mover: handed over five blocks short of it, two of eight went to and fro there for half an hour)
    }

    // ------------------------------------------------------------------ the fortress

    /** What the land loaded round about shows of a fortress: a blaze spawner, else the nearest nether bricks not walked to yet. */
    private void lookRound(long now) {
        if (now - lookedAt < 60) {
            return;
        }
        lookedAt = now;
        BlockPos me = self.blockPosition();
        double bestSpawner = Double.MAX_VALUE;
        double bestBricks = Double.MAX_VALUE;
        bricks = null;
        spawner = null;
        BlockPos wood = anyForest();
        forest = wood == null ? forest : wood;
        for (int cx = (me.getX() >> 4) - 8; cx <= (me.getX() >> 4) + 8; cx++) {
            for (int cz = (me.getZ() >> 4) - 8; cz <= (me.getZ() >> 4) + 8; cz++) {
                LevelChunk chunk = level().getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (var e : chunk.getBlockEntities().entrySet()) {
                    if (e.getValue() instanceof SpawnerBlockEntity && e.getKey().distSqr(me) < bestSpawner && Spawners.ofBlazes(e.getValue())) {
                        bestSpawner = e.getKey().distSqr(me);
                        spawner = e.getKey().immutable();
                    }
                }
                for (int i = 0; i < 7; i++) {
                    BlockPos middle = new BlockPos((cx << 4) + 8, (i << 4) + 8, (cz << 4) + 8);
                    if (middle.distSqr(me) < bestBricks && !seenBricks.contains(middle.asLong())
                            && chunk.getSection(chunk.getSectionIndex(middle.getY())).maybeHas(st -> st.is(Blocks.NETHER_BRICKS))) {
                        if (middle.distSqr(me) < 144) {
                            seenBricks.add(middle.asLong());
                            continue;
                        }
                        bestBricks = middle.distSqr(me);
                        bricks = middle;
                    }
                }
            }
        }
    }

    /** A place somebody found, near enough to go to; it is forgotten when one of us stands there and sees nothing. */
    @Nullable
    private BlockPos told(@Nullable BlockPos place) {
        return place != null && level().getGameTime() >= toldRest && place.distSqr(self.blockPosition()) < 800 * 800 ? place : null;
    }

    /** No way there: on our own till then. */
    private long toldRest;

    /** Ground of a warped forest in sight, else where another of us saw one. */
    @Nullable
    private BlockPos anyForest() {
        BlockPos wood = warpedForest();
        BlockPos told = told(bases().warpedForest);
        if (told == null ? wood != null : wood == null && Motor.horizontalDistance(self.position(), Vec3.atCenterOf(told)) < 32) {
            bases().warpedForest = wood;
            bases().setDirty();
            return wood;
        }
        return wood != null ? wood : told;
    }

    private boolean fortressTick(long now) {
        lookRound(now);
        BlockPos told = told(bases().blazeSpawner);
        if (spawner != null) {
            if (told == null) {
                bases().blazeSpawner = spawner;
                bases().setDirty();
            }
            return true;
        }
        if (told != null) {
            note = "to the blazes another of us found at " + told.toShortString();
            Trek.Status st = trek.to(told, 24);
            if (st == Trek.Status.WORKING) {
                return true;
            }
            if (st == Trek.Status.ARRIVED) { // (there, and no spawner to be seen)
                bases().blazeSpawner = null;
                bases().setDirty();
            } else {
                toldRest = now + 2400;
            }
        }
        if (bricks != null) {
            note = "nether bricks at " + bricks.toShortString();
            if (trek.to(bricks, 9) == Trek.Status.WORKING) {
                return true;
            }
            seenBricks.add(bricks.asLong());
            bricks = null;
            lookedAt = Long.MIN_VALUE / 2;
            return true;
        }
        return roam(now, 64);
    }

    /** Leg by leg outwards in a square spiral, {@code width} blocks between the turns. */
    private boolean roam(long now, int width) {
        if (firstWay < 0) {
            firstWay = self.getRandom().nextInt(4);
        }
        if (roam == null) {
            BlockPos at = roamFrom == null ? self.blockPosition() : roamFrom;
            Direction d = Direction.from2DDataValue((firstWay + leg) % 4);
            int y = level().dimension() == Level.NETHER ? net.minecraft.util.Mth.clamp(self.getBlockY(), 45, 85) : self.getBlockY();
            roam = at.relative(d, width * 2 * (1 + leg / 2)).atY(y);
        }
        note = "looks round, leg " + leg + " to " + roam.toShortString();
        Trek.Status st = trek.to(roam, 8);
        if (st != Trek.Status.WORKING) {
            roamFrom = st == Trek.Status.ARRIVED ? roam : self.blockPosition();
            roam = null;
            leg++;
            if (leg > 24) {
                leg = 0;
                firstWay = -1;
                return rest(now, 2400, "found nothing");
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ blazes and endermen

    /** Where we are walled in by the spawner, and the side with the window. */
    @Nullable
    private BlockPos nest;
    private Direction window = Direction.NORTH;
    private boolean shut;
    private int buildTicks;
    /** Ticks without a blaze in view, and how far from the spawner the next fort goes. */
    private int quiet;
    /** Ticks before blazes with the bow in hand and no arrow left. */
    private int dry;
    private int range = 14;
    /** The fort stands where they met us, not by the spawner; till this tick (and as long as there is somebody to fight). */
    private boolean camp;
    /** Cells of the wall no block will go into (a blaze or a friend is in them) and the ticks lost on them. */
    private final java.util.Map<BlockPos, Integer> stubborn = new java.util.HashMap<>();
    private long campUntil;

    private boolean campHere(long until, BlockPos towards) {
        nest = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ()); // (soul sand is lower than a block)
        camp = true;
        campUntil = until;
        stubborn.clear();
        trek.reset();
        face(towards);
        return true;
    }

    /** A fireball that is going to hit us: the shield up towards it (one that is stopped does not set us alight either, and the fire does more harm than the shot). */
    /** A ghast's fireball on its way to us goes back where it came from: behind the shield its blast still throws us off the bridge (soak: from full health, six of fifteen deaths were falls). */
    public boolean strikesBack() {
        var ball = nearest(level().getEntitiesOfClass(net.minecraft.world.entity.projectile.LargeFireball.class, self.getBoundingBox().inflate(24), p -> comesAtUs(p, 3.5 /* (meant for the one beside us, its blast takes us along: two at once off the same bridge) */) && self.hasLineOfSight(p)));
        if (ball == null) {
            return false;
        }
        note = "strikes the fireball back";
        self.stopUsingItem();
        draw = 0;
        motor.stop();
        motor.lookAt(ball.getBoundingBox().getCenter());
        if (gap(ball) <= self.getEntityReach()) {
            self.attack(ball);
            self.swing(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    private boolean comesAtUs(net.minecraft.world.entity.projectile.AbstractHurtingProjectile p, double beside) {
        Vec3 to = self.getBoundingBox().getCenter().subtract(p.position());
        double along = to.dot(p.getDeltaMovement().normalize());
        return p.getOwner() != self && along > 0 && to.lengthSqr() - along * along < beside * beside;
    }

    private boolean ward() {
        var shot = nearest(level().getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractHurtingProjectile.class, self.getBoundingBox().inflate(16), p -> comesAtUs(p, 1.5)));
        if (shot != null && self.getOffhandItem().is(Items.SHIELD)) {
            note = "holds the shield against a shot";
            motor.stop();
            motor.lookAt(shot.position());
            if (!self.isUsingItem() || self.getUsedItemHand() != InteractionHand.OFF_HAND) {
                self.stopUsingItem();
                draw = 0;
                motor.useHeldItem(InteractionHand.OFF_HAND);
                shotsWarded++;
            }
            return true;
        }
        if (self.isUsingItem() && self.getUsedItemHand() == InteractionHand.OFF_HAND) {
            self.stopUsingItem();
        }
        return false;
    }

    public int shotsWarded;

    private boolean fort(Vec3 near) {
        return nest != null && Vec3.atCenterOf(nest).distanceToSqr(near) < 9;
    }

    private void face(BlockPos towards) {
        Vec3 to = Vec3.atCenterOf(towards).subtract(Vec3.atCenterOf(nest));
        window = Direction.getNearest(to.x, 0, to.z);
    }
    public int blazesShot;

    /** Walled in by a blaze spawner (or on the way there), or on the dragon's island: the fight is run from here, not by the usual one, which loses to six of them in the open. */
    public boolean holdsGround() {
        if (self.tickCount != heldAt) {
            heldAt = self.tickCount;
            held = holds();
        }
        return held;
    }

    private int heldAt = -1;
    private boolean held;

    private boolean holds() {
        return needsCover() || nightOut() || passesBy() || underWay() && !atThroat().isEmpty() || underWay() && trek.onEdge() /* (who charges at somebody from a bridge ends in the lava) */ || stage == Stage.DRAGON || stage == Stage.PEARLS && (post != null || hunted()) || stage == Stage.RODS && spawner != null && !swordTurn() && self.blockPosition().distSqr(spawner) < 48 * 48;
    }

    /** A bow, and something to shoot with it (arrows picked up without one are none). */
    private boolean shoots() {
        return slotOf(Items.BOW) >= 0 && count(Items.ARROW) > 0;
    }

    /** Nothing to shoot with, and no more than two of them about for each of us here: out with the sword, as the usual fight does it, till it hurts (soak: ten sat walled in side by side, each waiting for two or less). */
    private boolean swordTurn() {
        if (shoots() || trek.overDrop(self.blockPosition()) /* (soak: charged at a blaze from the end of its bridge, into the lava) */ || self.getHealth() < self.getMaxHealth() * (sword || nest == null ? 0.5f : 0.85f)) {
            return sword = false;
        }
        int us = 1 + (int) party().stream().filter(c -> c != self && c.isAlive() && c.distanceTo(self) < 16 && c.getHealth() >= c.getMaxHealth() * 0.5f).count();
        return sword = level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(16), Entity::isAlive).size() <= 2 * us;
    }

    private boolean sword;

    public boolean onBrink() {
        return stage != Stage.NONE && trek.beside();
    }

    /** An enderman is after us, and there are the blocks for a post. */
    private boolean hunted() {
        EnderMan man = self.getLastHurtByMob() instanceof EnderMan m && self.tickCount - self.getLastHurtByMobTimestamp() < 200 ? m : stared;
        return man != null && man.isAlive() && man.getTarget() == self && man.distanceTo(self) < 32 && blocks() >= 8;
    }

    /** On the road through the Nether nobody runs: who does ends in the lava. It fights, or heals between four walls. */
    public boolean standsItsGround() {
        return underWay() && level().dimension() == Level.NETHER;
    }

    /** On the long road, whatever the stage. */
    public boolean underWay() {
        return stage != Stage.NONE && !digging(stage);
    }

    /** The spawner is the point of it all: no torches on it. */
    public boolean wantsSpawner() {
        return stage == Stage.RODS || stage == Stage.FORTRESS;
    }

    /**
     * A little fort by the spawner, as players do it: walls all round and one window. Blazes are shot (or hit, when they come to the window) through
     * it; hurt, the window is shut till we have eaten and healed; when none is left the rods are picked up.
     */
    public boolean rodsTick(long now) {
        lookRound(now);
        if (spawner == null) {
            return true;
        }
        List<net.minecraft.world.entity.monster.Monster> foes = level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, self.getBoundingBox().inflate(24),
                e -> e.isAlive() && (e instanceof Blaze || e.getTarget() == self) && self.hasLineOfSight(e));
        float health = self.getHealth() / self.getMaxHealth();
        Entity rod = nearest(level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(20, 10, 20), e -> e.getItem().is(Items.BLAZE_ROD) && e.isAlive()));
        if (rod == null && count(Items.ARROW) < 32) {
            rod = nearest(level().getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class, self.getBoundingBox().inflate(12, 4, 12),
                    a -> a.pickup == net.minecraft.world.entity.projectile.AbstractArrow.Pickup.ALLOWED && a.getDeltaMovement().lengthSqr() < 0.01 && !stubborn.containsKey(a.blockPosition())));
        }
        if (rod != null && !shut && (rod.distanceTo(self) < 2 || health > 0.8f && foes.isEmpty()
                && level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(14), Entity::isAlive).size() < 2)) { // (heard, if not seen)
            note = rod instanceof ItemEntity ? "a rod on the ground" : "an arrow on the ground";
            stopDrawing();
            if (!(rod instanceof ItemEntity) && rod.distanceTo(self) < 1.5) {
                stubborn.put(rod.blockPosition(), 40); // (in a wall: not to be had)
            }
            if (trek.to(rod.blockPosition(), 1) != Trek.Status.FAILED) {
                return true;
            }
        }
        if (self.onGround() && ward()) {
            return true;
        }
        if (foes.isEmpty() && !self.blockPosition().closerThan(spawner, 24) && moreBlocks()) {
            stopDrawing();
            return true; // (none left to get across with: soak, waited for blazes 71 blocks from their spawner till the end)
        }
        var close = nearest(after(4, e -> !(e instanceof Blaze) && motor.withinReach(e) && shows(e) != null));
        if (close != null) {
            strike(close); // a wither skeleton at our throat, on the way to the fort or at its window
            centre();
            return true;
        }
        if (nest != null && !self.blockPosition().equals(nest) && !level().getBlockState(nest).getCollisionShape(level(), nest).isEmpty()) {
            nest = null; // somebody has put a block there
        }
        if (nest == null || !camp && nest.distSqr(spawner) > 256) {
            nest = pickNest();
            if (nest == null) {
                note = "no place for a fort by " + spawner.toShortString();
                if (!foes.isEmpty()) {
                    return campHere(now + 300, nearest(foes).blockPosition());
                }
                Blaze heard = self.blockPosition().closerThan(spawner, 8) ? nearest(level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(24), Entity::isAlive)) : null; // (there already, and they are somewhere else)
                BlockPos to = heard == null ? spawner : heard.blockPosition();
                return trek.to(to, heard == null ? 5 : 3) == Trek.Status.WORKING || campHere(now + 1200, to);
            }
            face(spawner);
        }
        boolean hurt = self.getLastHurtByMob() != null && self.tickCount - self.getLastHurtByMobTimestamp() < 30;
        if ((!foes.isEmpty() || hurt) && self.onGround() && (Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(nest)) > 1.2 || Math.abs(self.getY() - nest.getY()) > 0.9) && level().getBlockState(self.blockPosition().below()).isFaceSturdy(level(), self.blockPosition().below(), Direction.UP)) {
            campHere(now + 300, foes.isEmpty() ? self.getLastHurtByMob().blockPosition() : nearest(foes).blockPosition()); // they come out to meet us: the walls go up right here
        } else if (foes.isEmpty() && camp && now > campUntil) {
            camp = false;
            nest = null;
            return true;
        }
        Vec3 middle = Vec3.atBottomCenterOf(nest);
        if (Motor.horizontalDistance(self.position(), middle) > 0.6 || Math.abs(self.getY() - nest.getY()) > 0.6) {
            note = "to the fort at " + nest.toShortString();
            stopDrawing();
            if (Motor.horizontalDistance(self.position(), middle) < 1.2 && Math.abs(self.getY() - nest.getY()) < 0.6) {
                motor.movePrecisely(middle);
                return true;
            }
            if (trek.to(nest, 0.9) == Trek.Status.FAILED) {
                return campHere(now + 600, spawner); // no way to it
            }
            return true;
        }
        if (level().getBlockState(nest).getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock) {
            self.gameMode.destroyBlock(nest); // a shot has set the floor alight: beaten out
        }
        shut = health < (shut ? 0.9f : 0.6f) && canHeal();
        holdFort(nearest(foes), now);
        centre();
        return true;
    }

    /** To the very middle of the nest: a wither skeleton hits at 1.6 blocks, wall or no wall, and that is a quarter of a block less than it is from there. */
    private void centre() {
        if (nest != null) {
            Vec3 middle = Vec3.atBottomCenterOf(nest);
            double off = Motor.horizontalDistance(self.position(), middle);
            if (off > 0.1 && off < 1.2) {
                motor.movePrecisely(middle);
            }
        }
    }

    /** The next block to dig for a line to a blaze near by that is in none of our windows: the wall on its side, then what stands behind that. */
    @Nullable
    private BlockPos gap;
    /** Ticks with a blaze in view that neither the sword nor an arrow gets to. */
    private int vain;

    /** @return true while there is something to dig */
    private boolean openUp(int ticks) {
        if (ticks % 40 == 0) {
            gap = loophole();
        }
        if (gap == null || level().getBlockState(gap).getCollisionShape(level(), gap).isEmpty()) {
            return false;
        }
        if (gap.distManhattan(nest.above()) == 1) {
            window = Direction.getNearest(gap.getX() - nest.getX(), 0, gap.getZ() - nest.getZ()); // (the old one is walled up, and this one dug, with the rest)
            gap = null;
            return true;
        }
        note = "digs for a line to a blaze at " + gap.toShortString();
        stopDrawing();
        Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(gap)));
        motor.mine(gap);
        return true;
    }

    /** (Soak: thirteen blazes behind the walls all round, four in their forts among them, and for 30000 ticks nobody saw anybody; and no more come while so many are there.) */
    @Nullable
    private BlockPos loophole() {
        Vec3 eye = self.getEyePosition();
        BlockPos best = null;
        double least = 16;
        for (Blaze b : level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(16), Entity::isAlive)) {
            Vec3 to = self.hasLineOfSight(b) ? b.getBoundingBox().getCenter() : b.getEyePosition(); // (its head is what we have to see, its body what we have to hit)
            var hit = level().clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, self));
            BlockPos at = hit.getBlockPos();
            double far = b.distanceTo(self);
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && far < least && at.getY() > nest.getY() && !at.equals(nest.above(2)) /* (neither the floor nor the roof) */
                    && at.closerToCenterThan(eye, 4.3) && level().getBlockState(at).getDestroySpeed(level(), at) >= 0 && !level().getBlockState(at).is(Blocks.SPAWNER)
                    && Direction.stream().allMatch(d -> level().getFluidState(at.relative(d)).isEmpty())
                    && level().getEntitiesOfClass(ClonePlayer.class, self.getBoundingBox().inflate(8), c -> c != self && c.isAlive() && c.controller().endgame().hasWall(at)).isEmpty()) {
                best = at;
                least = far;
            }
        }
        return best;
    }

    private boolean hasWall(BlockPos p) {
        return nest != null && (p.distManhattan(nest) <= 1 || p.distManhattan(nest.above()) <= 1);
    }

    /** In the fort: the walls up, healed behind them, or shooting through the window. */
    private boolean holdFort(@Nullable Entity foe, long now) {
        BlockPos hole = nest.above().relative(window);
        if (walls(shut)) {
            return true;
        }
        if (now % 100 == 0) {
            stubborn.clear();
        }
        motor.stop();
        if (shut) {
            note = "heals behind the shut window";
            stopDrawing();
            eat();
            return true;
        }
        if (level().getBlockState(hole).is(Blocks.SPAWNER)) {
            window = window.getClockWise(); // (not through the cage itself)
            return true;
        }
        if (!level().getBlockState(hole).getCollisionShape(level(), hole).isEmpty()) {
            Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(hole)));
            motor.mine(hole);
            return true;
        }
        if (foe == null) {
            vain = 0;
            note = "waits for blazes, arrows " + count(Items.ARROW) + " spawner " + (int) Math.sqrt(nest.distSqr(spawner)) + (camp ? " camp " : " nest ") + nest.toShortString() + " heard "
                    + level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(24), Entity::isAlive).size() + " window " + window;
            stopDrawing();
            Blaze heard = nearest(level().getEntitiesOfClass(Blaze.class, self.getBoundingBox().inflate(16), Entity::isAlive));
            if (++quiet >= 40 && openUp(quiet)) {
                return true;
            }
            if (quiet % 100 == 0 && heard != null) {
                face(heard.blockPosition()); // (the old window is walled up with the rest)
            }
            if (quiet > 900 && !camp) { // none comes into view from here: nearer to it
                quiet = 0;
                range = range <= 8 ? 14 : range - 3;
                nest = null;
                return true;
            }
            if (self.getFoodData().getFoodLevel() < 18 && eat()) {
                return true;
            }
            motor.lookAt(Vec3.atCenterOf(hole));
            return true;
        }
        quiet = 0;
        dry = shoots() ? 0 : dry + 1;
        note = "fights " + foe.getType().toShortString() + " " + (int) foe.distanceTo(self) + " away, arrows " + count(Items.ARROW);
        if (motor.withinReach(foe) && vain < 100 || !shoots()) {
            if (motor.withinReach(foe) && ++vain >= 40 && openUp(vain)) {
                return true; // (its head shows over the wall, and that is all we can do to it)
            }
            stopDrawing();
            motor.lookAt(foe);
            if (motor.swordReady() && motor.withinReach(foe) && motor.canHit(foe)) {
                motor.attack(foe);
                vain = 0;
            }
            return true;
        }
        return shoot(foe, now);
    }

    /** Two blocks high all round the nest, one at each corner and one over it, but for the window (with it when it is shut); true while a block is still to go up. */
    private boolean walls(boolean shut) {
        BlockPos hole = nest.above().relative(window);
        Vec3 middle = Vec3.atBottomCenterOf(nest);
        Direction left = window.getClockWise();
        Direction right = window.getCounterClockWise();
        Direction back = window.getOpposite();
        // (the feet first, the head on top of them, and the roof against a block that stands on the wall behind us; the corners last: whoever stands in one is a block and a
        // half away and hits through the wall, unseen. Soak: two were killed by wither skeletons behind the shut window. At the back a block at the height of its head keeps it
        // out and is no step up to the window; at the front one for the feet, the view goes over it)
        for (BlockPos p : new BlockPos[]{nest.relative(window), hole, nest.relative(left), nest.above().relative(left), nest.relative(right), nest.above().relative(right),
                nest.relative(back), nest.above().relative(back), nest.above(2).relative(back), nest.above(2),
                nest.relative(window).relative(left), nest.relative(window).relative(right), nest.above().relative(back).relative(left), nest.above().relative(back).relative(right)}) {
            if (p.getY() == nest.getY() && p.distManhattan(nest) == 2 && !level().getBlockState(p.below()).isFaceSturdy(level(), p.below(), Direction.UP)) {
                continue;
            }
            if ((shut || !p.equals(hole)) && level().getBlockState(p).canBeReplaced() && stubborn.getOrDefault(p, 0) < 9 /* (three tries, then the others first: they shoot meanwhile) */) {
                stubborn.merge(p, 1, Integer::sum);
                note = "builds the fort";
                stopDrawing();
                if (self.getBoundingBox().intersects(new AABB(p))) {
                    motor.movePrecisely(middle); // (not where we stand ourselves)
                    return true;
                }
                motor.stop();
                int slot = Equipment.pillarBlockSlot(self);
                if (slot >= 0 && ++buildTicks % 3 == 0) {
                    Equipment.select(self, slot);
                    if (!motor.placeBlockAt(p) && level().getBlockState(p.below()).canBeReplaced()) {
                        motor.placeBlockAt(p.below()); // over the edge: something for it to stand on first
                    }
                }
                if (slot >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Badly hurt with somebody after us on the way through the Nether: walled in where we stand until it is healed, as anybody would. */
    private boolean needsCover() {
        if (level().dimension() == Level.OVERWORLD && post == null) {
            // shot at and badly hurt: a cell against the arrows, and a meal in it (soak: they ran, and got the rest of them in the back). Not with a creeper about
            if (self.tickCount < noCover) {
                return covered = false;
            }
            float left = self.getHealth() / self.getMaxHealth();
            if (left >= (covered ? 0.9f : 0.5f) || !canHeal() || !covered && (blocks() < 10 || !self.onGround()) || !Config.get(Config.ALLOW_BLOCK_PLACING, true)) {
                return covered = false;
            }
            var foes = after(16, e -> true);
            return covered ? covered = foes.stream().noneMatch(e -> e instanceof net.minecraft.world.entity.monster.Creeper)
                    : !foes.isEmpty() && foes.stream().allMatch(e -> e instanceof net.minecraft.world.entity.monster.RangedAttackMob && e.distanceTo(self) > 3);
        }
        if (level().dimension() != Level.NETHER || stage == Stage.RODS || post != null || !underWay()) {
            return covered = false;
        }
        float health = self.getHealth() / self.getMaxHealth();
        if (covered) {
            return covered = health < 0.9f && canHeal();
        }
        return health < 0.5f && canHeal() && blocks() >= 10 && self.onGround()
                && !after(16, e -> stage != Stage.PEARLS || !(e instanceof EnderMan) /* (from them up on a post: ten blocks of wall are ten blows) */).isEmpty();
    }

    private boolean covered;

    private boolean coverTick(long now) {
        if (!covered) {
            covered = true;
            campHere(now, self.blockPosition().north());
        }
        note = "heals between four walls";
        if (Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(nest)) > 0.6 && Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(nest)) < 1.5) {
            motor.movePrecisely(Vec3.atBottomCenterOf(nest));
        } else if (Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(nest)) >= 1.5) {
            covered = false; // knocked out of it
        } else if (!walls(true)) {
            var foe = nearest(after(16, self::hasLineOfSight)); // through a gap where no block will hold (soak: seven arrows from two blocks off, on a ledge)
            if (foe != null && motor.withinReach(foe) && shows(foe) != null) {
                strike(foe);
                return true;
            }
            if (foe != null && self.tickCount - self.getLastHurtByMobTimestamp() < 10) {
                covered = false;
                noCover = self.tickCount + 200;
                return true;
            }
            motor.stop();
            stopDrawing();
            eat();
            centre();
        }
        return true;
    }

    /** No cover to be had here, till this tick. */
    private int noCover;

    /** Where it sits out this night. */
    @Nullable
    private BlockPos hole;
    private boolean morning;
    private int holeTicks;
    private int noHole;

    /**
     * Dark, out of doors, and next to nothing on: three blocks down into the ground and a lid on it till morning, as anybody does the first nights
     * (soak: 25 of the 26 that died above ground died at night, all but two with hardly any armour). Not with a player about to go along with, nor at home.
     */
    private boolean nightOut() {
        long time = level().getDayTime() % 24000L;
        boolean waited = hole != null && (time > 23200 || time < 2000) // (not up into the arms of those who stand round it: the sun sees to most of them)
                && !level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, self.getBoundingBox().inflate(12), Entity::isAlive).isEmpty();
        boolean day = (time < 13000 || time > 23200) && !waited;
        morning = day && hole != null && self.getY() < hole.getY() + 2.5 && holeTicks < 600 && !digging(stage) && level().dimension() == Level.OVERWORLD;
        if (morning) {
            return true; // up the way it came (left to the walking about, one in thirty was still down there at noon)
        }
        if (day || level().dimension() != Level.OVERWORLD || self.getArmorValue() >= 8 || digging(stage) || self.isCreative()
                || self.getFoodData().getFoodLevel() < 5 && self.controller().hungryNoFood()) {
            hole = null;
            return false;
        }
        if (hole != null && self.getY() > hole.getY() + 1.5 && !after(6, e -> true).isEmpty()) {
            hole = null; // found before it was down there: a fight (soak: seven blows of a zombie, to death, and it went on digging)
            noHole = self.tickCount + 200;
        }
        if (hole != null) {
            return true;
        }
        if (self.tickCount < noHole || !self.onGround() || self.isInWater()) {
            return false;
        }
        noHole = self.tickCount + 20;
        BlockPos at = self.blockPosition();
        if (depth() > 3 || !after(12, e -> true).isEmpty() || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || !Config.get(Config.ALLOW_BLOCK_PLACING, true)
                || bases().nearest(level().dimension(), self.position(), 24) != null
                || level().players().stream().anyMatch(p -> !(p instanceof ClonePlayer) && !p.isSpectator() && p.distanceToSqr(self) < 48 * 48)) {
            return false;
        }
        for (int i = 1; i <= 4; i++) {
            BlockState b = level().getBlockState(at.below(i));
            if (!b.isCollisionShapeFullBlock(level(), at.below(i)) || b.hasBlockEntity() || b.getDestroySpeed(level(), at.below(i)) < 0) {
                return false;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (!level().getFluidState(at.below(i).relative(d)).isEmpty()) {
                    return false;
                }
            }
        }
        holeTicks = 0;
        hole = at.below(3);
        return true;
    }

    private boolean holeTick(long now) {
        if (morning) {
            note = "out of its hole";
            holeTicks = trek.to(hole.above(3), 0.6) == Trek.Status.FAILED ? 600 : holeTicks + 1;
            return true;
        }
        note = "sits out the night in a hole";
        BlockPos feet = self.blockPosition();
        if (feet.getY() > hole.getY() || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(hole)) > 1) {
            if (++holeTicks > 1200 || trek.to(hole, 0.6) == Trek.Status.FAILED) {
                hole = null;
                noHole = self.tickCount + 1200;
            }
            return true;
        }
        holeTicks = 0;
        motor.stop();
        BlockPos lid = feet.above(2);
        int slot = Equipment.pillarBlockSlot(self);
        if (slot >= 0 && level().getBlockState(lid).canBeReplaced()) {
            Equipment.select(self, slot);
            motor.placeBlockAt(lid);
        } else if (!cooks(now, true)) {
            eat();
        }
        return true;
    }

    private int cookTicks;
    private long cookAfter;

    /** The meat in the bag, where nobody comes. */
    private boolean cooks(long now, boolean hidden) {
        if (cookTicks == 0 && (stageTicks % 20 != 0 || now < cookAfter || !Campfire.hasRaw(self) || !hidden && !Senses.threats(self.controller().perception(), self, now, 12).isEmpty())) {
            return false;
        }
        if (cookTicks++ < 3000 && self.controller().crafting().cookTick()) {
            note = "cooks";
            return true;
        }
        cookTicks = 0;
        cookAfter = now + 1200;
        return false;
    }

    /** A part of it that shows and can be hit (of one that stands in our window the legs, its head is above the roof), the middle first. */
    @Nullable
    private Vec3 shows(Entity e) {
        Vec3 eye = self.getEyePosition();
        AABB b = e.getBoundingBox();
        for (double y : e instanceof EnderMan ? new double[]{0.5, 0.15, 0.85, 0.98 /* (all that the sword reaches from a post) */} : new double[]{0.5, 0.85, 0.15}) {
            for (double x : new double[]{0.5, 0.05, 0.95}) {
                for (double z : new double[]{0.5, 0.05, 0.95}) {
                    Vec3 p = new Vec3(b.minX + x * b.getXsize(), b.minY + y * b.getYsize(), b.minZ + z * b.getZsize());
                    if (openTo(p)) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    private boolean openTo(Vec3 p) {
        Vec3 eye = self.getEyePosition();
        return p.closerThan(eye, self.getEntityReach()) && level().clip(new net.minecraft.world.level.ClipContext(eye, p, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, self)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** Hit from where we stand. */
    private boolean strike(net.minecraft.world.entity.Mob foe) {
        note = "hits " + foe.getType().toShortString();
        stopDrawing();
        motor.stop();
        Vec3 chest = new Vec3(foe.getX(), Math.min(self.getEyeY(), foe.getY() + 1.4), foe.getZ());
        if (foe instanceof EnderMan && openTo(chest)) {
            motor.lookAt(chest); // (looked in the eye from near it goes off somewhere else)
        } else {
            Vec3 part = shows(foe); // (a block before the middle of it: 1 fight in 20 stood still like that, sword in hand)
            if (part == null) {
                motor.lookAt(foe);
            } else {
                motor.lookAt(part);
            }
        }
        if (motor.swordReady() && motor.canHit(foe)) {
            motor.attack(foe);
            postTicks = 0;
        }
        return true;
    }

    /** Those who are after us, this near. */
    private List<net.minecraft.world.entity.Mob> after(double radius, java.util.function.Predicate<net.minecraft.world.entity.Mob> which) {
        return level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, self.getBoundingBox().inflate(radius), e -> e.isAlive() && e.getTarget() == self && which.test(e));
    }

    /** Only blazes and ghasts after us, on the way past: no fight with them on the brink of a lava sea (two of eight went into it), the shield up and on. */
    private boolean passesBy() {
        if (level().dimension() != Level.NETHER || stage != Stage.FORTRESS && stage != Stage.PEARLS && stage != Stage.GO_HOME) {
            return false;
        }
        List<net.minecraft.world.entity.Mob> all = after(24, e -> !(e instanceof EnderMan));
        return !all.isEmpty() && all.stream().allMatch(e -> e instanceof Blaze || e instanceof net.minecraft.world.entity.monster.Ghast || e.distanceTo(self) > 12);
    }

    /**
     * A free spot that sees the spawner from twelve to fifteen blocks: near enough for it to make blazes, far enough for most of their shots to go wide (they spread by four blocks there) and
     * for the walls to be up before the first of them. The more walls it has already the better.
     */
    @Nullable
    private BlockPos pickNest() {
        BlockPos best = null;
        double bestScore = -1e9;
        var others = level().getEntitiesOfClass(ClonePlayer.class, self.getBoundingBox().inflate(40), c -> c != self && c.isAlive());
        for (BlockPos p : BlockPos.betweenClosed(spawner.offset(-15, -5, -15), spawner.offset(15, 5, 15))) {
            double d = Math.sqrt(p.distSqr(spawner));
            if (d < 6 || d > 15 || !level().getBlockState(p).canBeReplaced() || !level().getBlockState(p.above()).canBeReplaced() || !level().getFluidState(p).isEmpty()
                    || !level().getBlockState(p.below()).isFaceSturdy(level(), p.below(), Direction.UP)) {
                continue;
            }
            Vec3 eye = Vec3.atBottomCenterOf(p).add(0, 1.62, 0);
            if (others.stream().anyMatch(c -> c.controller().endgame().fort(eye) || c.position().distanceToSqr(eye) < 9)) {
                continue; // (each its own walls)
            }
            var hit = level().clip(new net.minecraft.world.level.ClipContext(eye, Vec3.atCenterOf(spawner), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, self));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && !hit.getBlockPos().equals(spawner)) {
                continue;
            }
            double score = -Math.abs(d - range) - Math.sqrt(p.distSqr(self.blockPosition())) /* (on our side of it: the way there does not lead past them) */;
            for (Direction s : Direction.Plane.HORIZONTAL) {
                score -= level().getBlockState(p.relative(s)).canBeReplaced() && level().getBlockState(p.relative(s).below()).canBeReplaced() ? 1 : 0;
                score += level().getBlockState(p.relative(s)).canBeReplaced() ? 0 : 0.5;
                score += level().getBlockState(p.relative(s).above()).canBeReplaced() ? 0 : 0.5;
            }
            if (score > bestScore) {
                bestScore = score;
                best = p.immutable();
            }
        }
        return best;
    }

    /** The foot of the post we fight endermen from: they hit from feet to feet and 1.4 blocks at most, our sword reaches down to them. */
    @Nullable
    private BlockPos post;
    private int height;
    /** Where the next one goes, on the way there. */
    @Nullable
    private BlockPos foot;
    private int footTicks;
    /** The cell of the last hop, where the next block goes. */
    @Nullable
    private BlockPos hop;
    private int climbing;
    private int postTicks;
    /** Ticks on the post with no enderman in sight. */
    private int idle;
    @Nullable
    private EnderMan stared;
    private int stares;
    private final java.util.Map<java.util.UUID, Long> leftAlone = new java.util.HashMap<>();

    /** When it last was after endermen: those who are put their pearls together. */
    private long hunted = Long.MIN_VALUE / 2;
    @Nullable
    private ClonePlayer keeper;
    private int poolTicks;
    private long poolRest;

    private static boolean forEyes(ItemStack s) {
        return s.is(Items.ENDER_PEARL) || s.is(Items.ENDER_EYE) || s.is(Items.BLAZE_ROD) || s.is(Items.BLAZE_POWDER);
    }

    private int pearls() {
        return count(Items.ENDER_PEARL) + count(Items.ENDER_EYE);
    }

    private int dust() {
        return count(Items.ENDER_EYE) + powder();
    }

    /** Whom the pearls (and rods) of the party go to: the one with most pearls, once there are enough together and nobody has enough alone. */
    @Nullable
    private ClonePlayer keeper(long now) {
        int all = 0;
        int dust = 0;
        int best = 0;
        ClonePlayer most = null;
        for (ClonePlayer c : party()) {
            Endgame other = c.controller().endgame();
            int has = other.pearls();
            if (has >= EYES && other.dust() >= EYES || now - other.hunted > 200 || now < other.poolRest) {
                continue;
            }
            all += has;
            dust += other.dust();
            if (has > best || has == best && most != null && c.getId() < most.getId()) {
                best = has;
                most = c;
            }
        }
        return all >= EYES && dust >= EYES ? most : null;
    }

    /** Sixteen hunters had twenty-two pearls and not one of them thirteen: the others bring theirs to the keeper, who waits for them. */
    private boolean pool(long now) {
        if (now < poolRest || pearls() + dust() == 0) {
            keeper = null;
            return false;
        }
        if ((now + self.getId()) % 20 == 0) {
            keeper = keeper(now);
        }
        Endgame other = keeper == null ? this : keeper.controller().endgame();
        boolean pearls = other.pearls() < EYES && pearls() > 0;
        boolean dust = other.dust() < EYES && dust() > 0;
        if (keeper == null || !pearls && !dust) {
            poolTicks = 0;
            return false;
        }
        if (++poolTicks > 6000) {
            return noPool(now);
        }
        if (keeper == self) {
            note = "waits for the pearls of the others";
            motor.stop();
            return true;
        }
        if (self.distanceTo(keeper) > 2.5 || !self.hasLineOfSight(keeper)) {
            note = "takes its pearls to " + keeper.getGameProfile().getName();
            return trek.to(keeper.blockPosition(), 2) != Trek.Status.FAILED || noPool(now);
        }
        motor.stop();
        Vec3 to = keeper.position().subtract(self.position());
        self.setYRot((float) Math.toDegrees(net.minecraft.util.Mth.atan2(to.z, to.x)) - 90f);
        self.setXRot(30f);
        var bag = self.getInventory();
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack s = bag.getItem(i);
            if (forEyes(s) && (s.is(Items.ENDER_EYE) || (s.is(Items.ENDER_PEARL) ? pearls : dust))) {
                ItemAid.gift(self.drop(bag.removeItemNoUpdate(i), false, true), keeper.getUUID());
            }
        }
        com.rlclones.RLClones.LOGGER.info("QUEST {} hands its pearls to {}", self.getGameProfile().getName(), keeper.getGameProfile().getName());
        trek.reset();
        keeper = null;
        return true;
    }

    /** They do not come together: each on its own again for a while. */
    private boolean noPool(long now) {
        poolRest = now + 3000;
        poolTicks = 0;
        keeper = null;
        trek.reset();
        return false;
    }

    public boolean huntEndermen(long now) {
        hunted = now;
        EnderMan man = nearest(level().getEntitiesOfClass(EnderMan.class, self.getBoundingBox().inflate(48, 16, 48),
                e -> e.isAlive() && now >= leftAlone.getOrDefault(e.getUUID(), 0L) && (e.getTarget() == self || self.hasLineOfSight(e))));
        EnderMan after = nearest(level().getEntitiesOfClass(EnderMan.class, self.getBoundingBox().inflate(32), e -> e.isAlive() && e.getTarget() == self && (now >= leftAlone.getOrDefault(e.getUUID(), 0L) || self.getLastHurtByMob() == e && self.tickCount - self.getLastHurtByMobTimestamp() < 100)));
        man = after == null ? man : after; // (one that is after us before one that minds its own business)
        boolean angry = after != null;
        ItemEntity pearl = nearest(level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(20, 10, 20), e -> forEyes(e.getItem()) && e.isAlive() && !ItemAid.giftForOther(e, self)));
        if (pearl != null && (!angry || pearl.distanceTo(self) < 2)) {
            post = null;
            note = "a pearl on the ground";
            if (trek.to(pearl.blockPosition(), 1) != Trek.Status.FAILED) {
                return true;
            }
        }
        if (post != null) {
            return postTick(man, angry, now);
        }
        if (!angry && pool(now)) {
            return true;
        }
        if (fendsOff()) {
            foot = null;
            return true;
        }
        if (man != null && blocks() >= 8 && (angry || self.getHealth() >= self.getMaxHealth() * 0.8f)) {
            if (!self.onGround() && !self.onClimbable() && !self.isInWater() && !self.isInLava()) {
                return true; // land first (each hop on the way there it had thought of the forest again, and never arrived)
            }
            BlockPos here = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
            if (foot == null || footTicks++ > 100 || foot.distSqr(here) > 100) {
                foot = postPlace(here);
                footTicks = 0;
            }
            if (foot != null && !foot.equals(here)) {
                if (angry && motor.withinReach(man) && self.getAttackStrengthScale(0.5f) >= 0.9f) {
                    return strike(man); // a blow whenever the sword is ready, and on
                }
                if (trek.to(foot, 0.7) == Trek.Status.WORKING) {
                    note = "to a place for a post, " + foot.toShortString();
                    return true;
                }
            }
            int high = foot == null ? 0 : postHeight(here);
            foot = null; // (there, or no way to it: another one next time)
            if (high > 0) {
                post = here;
                height = high;
                hop = null;
                climbing = postTicks = idle = 0;
                trek.reset();
                return true;
            }
            if (angry && motor.withinReach(man)) {
                return strike(man); // no room for one
            }
            if (angry && man.distanceTo(self) < 8 && trek.to(man.blockPosition(), 1.5) != Trek.Status.FAILED) {
                note = "goes for the enderman"; // (three blocks above it, neither got at the other)
                return true;
            }
        }
        if (level().dimension() != Level.NETHER) {
            return rest(now, 1200, "no endermen about");
        }
        if (forest == null && now - lookedAt >= 60) {
            lookedAt = now;
            forest = anyForest();
        }
        if (forest != null) {
            note = "through the warped forest, to " + forest.toShortString();
            Trek.Status st = trek.to(forest, 4);
            if (st != Trek.Status.WORKING) {
                toldRest = st == Trek.Status.FAILED ? now + 2400 : toldRest;
                forest = null; // on to another part of it
            }
            return true;
        }
        return roam(now, 64);
    }

    /** Those endermen that will be at our throat in a moment, when there is a shield to meet them with. */
    private List<EnderMan> atThroat() {
        return post != null || !self.getOffhandItem().is(Items.SHIELD) ? List.of()
                : level().getEntitiesOfClass(EnderMan.class, self.getBoundingBox().inflate(4), e -> e.isAlive() && e.getTarget() == self && e.distanceTo(self) < 4);
    }

    private boolean parrying;

    private boolean fendsOff() {
        List<EnderMan> men = self.onGround() ? atThroat() : List.of();
        if (men.isEmpty() && parrying && self.isUsingItem() && self.getUsedItemHand() == InteractionHand.OFF_HAND) {
            self.stopUsingItem();
        }
        parrying = !men.isEmpty();
        return parrying && parry(men);
    }

    /** When each of them struck last (or came near enough to). */
    private final java.util.Map<java.util.UUID, Integer> struck = new java.util.HashMap<>();
    public int parries;

    /**
     * Endermen at our throat and no post under us: the shield up towards them, and a blow right after each of theirs (the next comes a second later) or before they are near enough for one
     * (1.4 blocks; the sword reaches three). Soak: seven of ten died on the few steps to a place for a post, or climbing one, a blow a second and none given back.
     */
    private boolean parry(List<EnderMan> men) {
        EnderMan due = null;
        EnderMan prey = null;
        int longest = 12;
        for (EnderMan m : men) {
            if (m.distanceTo(self) > 2.4) {
                struck.remove(m.getUUID());
            } else {
                struck.putIfAbsent(m.getUUID(), self.tickCount - 13);
                if (m.swinging && m.swingTime <= 0) {
                    struck.put(m.getUUID(), self.tickCount);
                }
                int since = self.tickCount - struck.get(m.getUUID());
                if (since > longest && since < 45 /* (it does not get at us) */) {
                    longest = since;
                    due = m;
                }
            }
            if ((prey == null || m.getHealth() < prey.getHealth()) && motor.withinReach(m) && shows(m) != null) {
                prey = m;
            }
        }
        note = "parries " + men.size();
        boolean ready = motor.swordReady();
        if (due == null && prey != null && ready) {
            if (self.isUsingItem()) {
                self.stopUsingItem();
            }
            return strike(prey);
        }
        EnderMan man = due != null ? due : nearest(men);
        motor.stop();
        motor.lookAt(new Vec3(man.getX(), Math.min(self.getEyeY(), man.getY() + 1.4), man.getZ())); // (not in the eye)
        if (!self.isUsingItem()) {
            motor.useHeldItem(InteractionHand.OFF_HAND);
            parries++;
        }
        return true;
    }

    private boolean free(BlockPos p) {
        return !level().getBlockState(p).blocksMotion() && level().getFluidState(p).isEmpty();
    }

    /** How high a post on this cell must be so that no enderman beside it gets at us; 0 when there is no room for one. */
    private int postHeight(BlockPos foot) {
        for (int y = 0; y < 4; y++) {
            if (!free(foot.above(y))) {
                return 0;
            }
        }
        for (int h = 2; h <= 3 /* (from higher up the sword does not reach them) */ && free(foot.above(h + 2)); h++) {
            boolean reached = false;
            for (BlockPos p : BlockPos.betweenClosed(foot.offset(-1, h - 1, -1), foot.offset(1, h + 1, 1))) {
                reached |= (p.getX() != foot.getX() || p.getZ() != foot.getZ()) && level().getBlockState(p.below()).blocksMotion() && free(p) && free(p.above()) && free(p.above(2));
            }
            if (!reached) {
                return h;
            }
        }
        return 0;
    }

    /** The nearest place for a post, best with ground all round it for them to come up to; null when there is none. */
    @Nullable
    private BlockPos postPlace(BlockPos here) {
        BlockPos best = null;
        double bestCost = 1e9;
        for (BlockPos p : BlockPos.betweenClosed(here.offset(-6, -3, -6), here.offset(6, 3, 6))) {
            double cost = Math.sqrt(p.distSqr(here));
            if (cost >= bestCost || !level().getBlockState(p.below()).blocksMotion()) {
                continue;
            }
            int h = postHeight(p);
            if (h == 0) {
                continue;
            }
            cost += h - 2;
            int holes = 0;
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, -1, 1))) {
                int deep = 0;
                while (deep < 5 && !level().getBlockState(q.below(deep)).blocksMotion()) {
                    deep = level().getFluidState(q.below(deep)).isEmpty() ? deep + 1 : 9;
                }
                cost += deep > 1 ? 0.5 : 0;
                holes += deep > 4 ? 1 : 0;
            }
            if (holes < 3 /* (never on a bridge: one blow in the middle of the hop, and down it goes) */ && cost < bestCost) {
                bestCost = cost;
                best = p.immutable();
            }
        }
        return best;
    }

    private boolean postTick(@Nullable EnderMan man, boolean angry, long now) {
        boolean other = self.getLastHurtByMob() != null && !(self.getLastHurtByMob() instanceof EnderMan) && self.tickCount - self.getLastHurtByMobTimestamp() < 100;
        idle = man == null ? idle + 1 : 0;
        if (angry && ++postTicks > 400) {
            leftAlone.put(man.getUUID(), now + 2400); // it cannot come to us (in a hole, across the lava): on to the next one
            postTicks = 0;
        }
        Vec3 middle = Vec3.atBottomCenterOf(post);
        if (idle > 100 || other || Motor.horizontalDistance(self.position(), middle) > 0.75) { // (knocked off it: the next one right where we are, it is only two blocks)
            post = null;
            return true;
        }
        if (!self.onGround() || self.getY() < post.getY() + height - 0.05) {
            note = "up on a post, " + after(32, e -> e instanceof EnderMan).size() + " after us";
            int slot = Equipment.pillarBlockSlot(self);
            if (slot < 0 || ++climbing > 100) {
                post = null;
                return true;
            }
            Equipment.select(self, slot);
            motor.movePrecisely(middle);
            if (self.onGround()) {
                if (Motor.horizontalDistance(self.position(), middle) < 0.25) {
                    hop = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
                    self.jumpFromGround();
                }
            } else if (hop != null && self.getY() >= hop.getY() + 1) {
                motor.placeBlockAt(hop);
            }
            return true;
        }
        climbing = 0;
        motor.stop();
        motor.sneak(true);
        if (man != null && angry && motor.withinReach(man)) {
            return strike(man);
        }
        if (self.getHealth() < self.getMaxHealth() * 0.9f && eat()) { // (hungry it would neither heal nor stare, and stand here for good)
            note = "eats on the post";
            return true;
        }
        Equipment.select(self, Equipment.bestWeaponSlot(self));
        if (man != null && !angry && self.getHealth() >= self.getMaxHealth() * 0.8f) {
            note = "stares at an enderman " + (int) man.distanceTo(self) + " away";
            stares = man == stared ? stares + 1 : 0;
            stared = man;
            postTicks = 0;
            if (stares > 100) {
                leftAlone.put(man.getUUID(), now + 1200); // it does not mind
            }
            motor.lookAt(man.getEyePosition());
            return true;
        }
        note = "waits on the post" + (man == null ? "" : String.format(java.util.Locale.ROOT, " %.1f %.1f %.1f %s", man.getX() - self.getX(), man.getY() - self.getY(), man.getZ() - self.getZ(), angry));
        motor.lookAt(man == null ? self.getEyePosition().add(1, 0, 0) : self.getEyePosition().scale(2).subtract(man.getEyePosition())); // (they do not come on while they are looked at)
        return true;
    }

    /** A warped forest seen on the way. */
    @Nullable
    private BlockPos forest;

    /** A piece of ground of a warped forest in the loaded land (endermen are thick there): any one of it when we are in it already, else the nearest. */
    @Nullable
    private BlockPos warpedForest() {
        BlockPos me = self.blockPosition();
        boolean inIt = level().getBiome(me).is(Biomes.WARPED_FOREST);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -112; dx <= 112; dx += 16) {
            for (int dz = -112; dz <= 112; dz += 16) {
                BlockPos p = me.offset(dx, 0, dz);
                LevelChunk chunk = level().getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
                if (chunk == null || !level().getBiome(p.atY(60)).is(Biomes.WARPED_FOREST)) {
                    continue;
                }
                for (int y = 100; y > 32; y--) {
                    BlockPos q = p.atY(y);
                    if (chunk.getBlockState(q).is(Blocks.WARPED_NYLIUM) && !chunk.getBlockState(q.above()).blocksMotion()) {
                        double score = inIt ? self.getRandom().nextDouble() : p.distSqr(me);
                        if (score < bestScore && q.distSqr(me) > 100) {
                            bestScore = score;
                            best = q.above();
                        }
                        break;
                    }
                }
            }
        }
        return best;
    }

    @Nullable
    private <T extends Entity> T nearest(List<T> all) {
        T best = null;
        for (T e : all) {
            if (best == null || e.distanceToSqr(self) < best.distanceToSqr(self)) {
                best = e;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ the stronghold

    @Nullable
    private EyeOfEnder eye;
    private Vec3 thrownFrom = Vec3.ZERO;
    private Vec3 seenAt = Vec3.ZERO;
    @Nullable
    private Vec3 lastWay;
    private int stride = 192;
    /** Where the last eye told us to go. */
    @Nullable
    private BlockPos way;
    /** Over the stronghold (the eye went down here). */
    @Nullable
    private BlockPos site;
    @Nullable
    private BlockPos frame;
    private int missing = 12;
    public int eyesThrown;

    private boolean searchTick(long now) {
        if (site != null || stageTicks % 100 == 1) {
            lookForFrames(now);
            if (frame != null) {
                return true;
            }
        }
        if (eye != null) {
            motor.stop();
            motor.lookAt(eye.position());
            if (eye.isAlive() && eye.tickCount < 100) {
                seenAt = eye.position();
                return true;
            }
            eye = null;
            Vec3 flat = seenAt.subtract(thrownFrom).multiply(1, 0, 1);
            if (flat.length() < 9) {
                site = BlockPos.containing(seenAt.x, 34, seenAt.z); // it came down right here
                note = "the stronghold is under " + site.toShortString();
                return true;
            }
            Vec3 to = flat.normalize();
            if (firstWayTo != null) { // two eyes from two places: where their ways cross is the stronghold
                double cross = firstWayTo.x * to.z - firstWayTo.z * to.x;
                Vec3 between = thrownFrom.subtract(firstFrom);
                double t = (between.x * to.z - between.z * to.x) / cross;
                if (Math.abs(cross) > 0.01 && t > 0 && t < 6000) {
                    way = BlockPos.containing(firstFrom.add(firstWayTo.scale(t)));
                    com.rlclones.RLClones.LOGGER.info("QUEST {} the ways of two eyes cross at {}", self.getGameProfile().getName(), way.toShortString());
                    firstWayTo = null;
                    return true;
                }
            }
            firstFrom = thrownFrom;
            firstWayTo = to;
            if (lastWay == null) {
                lastWay = to;
                way = BlockPos.containing(self.position().add(to.yRot((float) (Math.PI / 2)).scale(80))); // aside, for the second throw
                return true;
            }
            if (lastWay != null && to.dot(lastWay) < 0) {
                stride = Math.max(24, stride / 2); // past it
            }
            lastWay = to;
            way = BlockPos.containing(self.position().add(to.scale(stride)));
        }
        if (site != null) {
            note = "digs down to the stronghold " + site.toShortString();
            Trek.Status st = approach(site, 6);
            if (st == Trek.Status.WORKING) {
                return true;
            }
            // down there and no frames in the loaded land (or no way): a look round at that depth
            return roam(now, 32);
        }
        if (way != null) {
            if (level().hasChunkAt(way)) {
                way = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, way);
            }
            note = "after the eye to " + way.toShortString();
            Trek.Status st = approach(way, 6);
            if (st == Trek.Status.ARRIVED) {
                way = null;
            }
            return st != Trek.Status.FAILED || rest(now, 600, "no way after the eye"); // (not another eye for it)
        }
        if (!self.onGround() && !self.isInWater() || self.isUsingItem()) {
            return true;
        }
        if (!level().canSeeSky(self.blockPosition().above())) {
            if (clearing == null || stageTicks % 200 == 0) {
                clearing = openSky();
            }
            note = "up to the open sky at " + clearing.toShortString();
            return trek.to(clearing, 0.6) != Trek.Status.FAILED || rest(now, 400, "no way up to the sky");
        }
        int slot = slotOf(Items.ENDER_EYE);
        if (slot < 0) {
            return false;
        }
        Set<Integer> before = new HashSet<>();
        AABB area = self.getBoundingBox().inflate(6);
        level().getEntitiesOfClass(EyeOfEnder.class, area).forEach(e -> before.add(e.getId()));
        Equipment.select(self, slot);
        motor.stop();
        thrownFrom = seenAt = self.position();
        motor.useHeldItem(InteractionHand.MAIN_HAND);
        for (EyeOfEnder e : level().getEntitiesOfClass(EyeOfEnder.class, area)) {
            if (!before.contains(e.getId())) {
                eye = e;
                eyesThrown++;
                return true;
            }
        }
        return rest(now, 1200, "the eye did not fly");
    }

    /** Where the sky is open nearest to here (not the top of the tree above us); straight up when there is no such place. */
    private BlockPos openSky() {
        BlockPos me = self.blockPosition();
        BlockPos best = null;
        for (BlockPos q : BlockPos.betweenClosed(me.offset(-16, 0, -16), me.offset(16, 0, 16))) {
            BlockPos p = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, q);
            if (level().canSeeSky(p) && Math.abs(p.getY() - me.getY()) < 24 && (best == null || p.distSqr(me) < best.distSqr(me))) {
                best = p;
            }
        }
        return best == null ? level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, me) : best;
    }

    @Nullable
    private BlockPos clearing;
    /** Where the last eye was thrown and which way it flew. */
    @Nullable
    private Vec3 firstFrom;
    @Nullable
    private Vec3 firstWayTo;
    /** A place on dry land to go down from when there is no way straight to it (a stronghold under the sea), and how many were tried. */
    @Nullable
    private BlockPos detour;
    private int detours;

    private Trek.Status approach(BlockPos to, double near) {
        if (detour != null) {
            Trek.Status st = trek.to(detour, 2);
            if (st == Trek.Status.WORKING) {
                return st;
            }
            detour = st == Trek.Status.ARRIVED && detour.getY() > to.getY() + 8 ? detour.atY(to.getY()) : null; // on land: straight down to its depth; down there: across
            return Trek.Status.WORKING;
        }
        Trek.Status st = trek.to(to, near);
        if (st != Trek.Status.FAILED) {
            return st;
        }
        BlockPos me = self.blockPosition();
        int skip = detours++ % 12;
        for (int i = 0; i < 160; i++) { // (rings of sixteen, twelve blocks apart)
            double a = i * Math.PI / 8;
            double r = 12 + i / 16 * 12;
            BlockPos p = me.offset((int) (Math.cos(a) * r), 0, (int) (Math.sin(a) * r));
            if (!level().hasChunkAt(p)) {
                continue;
            }
            p = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p);
            if (level().getFluidState(p.below()).isEmpty() && Math.abs(p.getY() - me.getY()) < 60 && skip-- == 0) {
                detour = p;
                return Trek.Status.WORKING;
            }
        }
        return Trek.Status.FAILED;
    }

    private int slotOf(Item item) {
        for (int i = 0; i < self.getInventory().items.size(); i++) {
            if (self.getInventory().items.get(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    /** ponytail: frames are taken from the loaded land, not from what is in sight; walk the corridors by eye if that ever feels like cheating. */
    private List<BlockPos> frames() {
        List<BlockPos> out = new ArrayList<>();
        BlockPos me = self.blockPosition();
        for (int cx = (me.getX() >> 4) - 7; cx <= (me.getX() >> 4) + 7; cx++) {
            for (int cz = (me.getZ() >> 4) - 7; cz <= (me.getZ() >> 4) + 7; cz++) {
                LevelChunk chunk = level().getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (int i = 0; i < chunk.getSectionsCount(); i++) {
                    if (!chunk.getSection(i).maybeHas(st -> st.is(Blocks.END_PORTAL_FRAME))) {
                        continue;
                    }
                    int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
                    for (BlockPos p : BlockPos.betweenClosed(cx << 4, y0, cz << 4, (cx << 4) + 15, y0 + 15, (cz << 4) + 15)) {
                        if (chunk.getBlockState(p).is(Blocks.END_PORTAL_FRAME)) {
                            out.add(p.immutable());
                        }
                    }
                }
            }
        }
        return out;
    }

    private void lookForFrames(long now) {
        if (now - lookedAt < 60) {
            return;
        }
        lookedAt = now;
        frame = null;
        missing = 0;
        BlockPos me = self.blockPosition();
        for (BlockPos p : frames()) {
            if (level().getBlockState(p).getValue(EndPortalFrameBlock.HAS_EYE)) {
                BlockPos in = p.relative(level().getBlockState(p).getValue(EndPortalFrameBlock.FACING));
                if (level().getBlockState(in).is(Blocks.END_PORTAL) && bases().endPortal == null) {
                    bases().endPortal = in;
                    bases().setDirty();
                }
                continue;
            }
            missing++;
            if (frame == null || p.distSqr(me) < frame.distSqr(me)) {
                frame = p;
            }
        }
    }

    private boolean framesTick() {
        long now = level().getGameTime();
        BlockPos p = frame;
        if (p == null || !level().getBlockState(p).is(Blocks.END_PORTAL_FRAME) || level().getBlockState(p).getValue(EndPortalFrameBlock.HAS_EYE)) {
            lookedAt = Long.MIN_VALUE / 2;
            lookForFrames(now);
            return true;
        }
        note = missing + " frames without an eye, next " + p.toShortString();
        if (self.getEyePosition().distanceTo(Vec3.atCenterOf(p)) > 3.8) {
            return approach(p.above(), 2.5) != Trek.Status.FAILED || rest(now, 400, "no way to the frame");
        }
        motor.stop();
        motor.lookAt(Vec3.atCenterOf(p));
        if (stageTicks % 5 == 0) {
            Equipment.select(self, slotOf(Items.ENDER_EYE));
            motor.useOnTopFace(p);
            lookedAt = Long.MIN_VALUE / 2;
            lookForFrames(now);
        }
        return true;
    }

    private boolean endPortalTick(long now) {
        BlockPos p = bases().endPortal;
        if (p == null) {
            return false;
        }
        if (level().getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) != null && !level().getBlockState(p).is(Blocks.END_PORTAL)) {
            bases().endPortal = null;
            bases().setDirty();
            return true;
        }
        note = "into the End at " + p.toShortString();
        double away = Motor.horizontalDistance(self.position(), Vec3.atCenterOf(p));
        if (away > 2.2 || Math.abs(self.getY() - p.getY()) > 2.5) {
            return approach(p.above(), 2) != Trek.Status.FAILED || rest(now, 600, "no way to the End portal");
        }
        motor.dare();
        motor.moveToward(Vec3.atCenterOf(p));
        if (self.horizontalCollision) {
            motor.jump();
        }
        return true;
    }

    // ------------------------------------------------------------------ the dragon

    public int crystalsShot;
    private int draw;

    /** No bow: the crystal to go up to, one that nobody else is at. */
    @Nullable
    private EndCrystal byHand() {
        if (aimed != null && aimed.isAlive() && !caged.contains(aimed.getUUID())) {
            return aimed;
        }
        nest = null;
        aimedTicks = 0;
        stands = 0;
        return aimed = nearest(level().getEntitiesOfClass(EndCrystal.class, new AABB(-64, 0, -64, 64, 200, 64), e -> e.isAlive() && e.getY() > 70 && !caged.contains(e.getUUID())
                && party().stream().noneMatch(c -> c != self && c.controller().endgame().aimed == e)));
    }

    /** The foot of the tower we are on top of. */
    @Nullable
    private BlockPos towerFoot;

    /** Off a tower the way one came, and not by a bridge through the air to where one is going: the dragon sweeps that clean (seven of sixteen). */
    private boolean comesDown() {
        if (self.getY() < 72) {
            towerFoot = null;
            return false;
        }
        if (towerFoot == null || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(towerFoot)) > 14) {
            towerFoot = null;
            for (BlockPos p : BlockPos.betweenClosed(self.blockPosition().offset(-9, 0, -9), self.blockPosition().offset(9, 0, 9))) {
                BlockPos ground = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, p);
                if (ground.getY() > 45 && ground.getY() < 70 && (towerFoot == null || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(ground)) < Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(towerFoot)))) {
                    towerFoot = ground;
                }
            }
        }
        note = "down from the tower";
        stopDrawing();
        BlockPos under = self.blockPosition().below();
        BlockState pillar = level().getBlockState(under);
        if (self.onGround() && !pillar.is(Blocks.OBSIDIAN) && pillar.isCollisionShapeFullBlock(level(), under) && pillar.getDestroySpeed(level(), under) >= 0
                && level().getBlockState(under.below()).isCollisionShapeFullBlock(level(), under.below())) { // the pillar we came up by, from the top
            trek.reset();
            motor.stop();
            Equipment.select(self, Equipment.bestToolSlot(self, pillar));
            motor.mine(under);
            return true;
        }
        return towerFoot != null && trek.to(towerFoot, 2) != Trek.Status.FAILED;
    }

    /** Up beside it, four walls with a window towards it, and a blow through that: what comes back through so small a hole is a third of the blast, and nobody is thrown off. */
    private boolean climbsTo(EndCrystal crystal, long now) {
        stopDrawing();
        if (++aimedTicks > 9000 || stands > 3) {
            caged.add(crystal.getUUID());
            return true;
        }
        if (nest == null) {
            if (Motor.horizontalDistance(self.position(), crystal.position()) > 12 && comesDown() || moreBlocks()) {
                return true;
            }
            Vec3 off = self.position().subtract(crystal.position());
            Direction side = Direction.getNearest(off.x, 0, off.z);
            for (int i = 0; i < stands; i++) {
                side = side.getClockWise();
            }
            nest = crystal.blockPosition().relative(side, 3).below();
            window = side.getOpposite();
            stubborn.clear();
        }
        Vec3 middle = Vec3.atBottomCenterOf(nest);
        double off = Motor.horizontalDistance(self.position(), middle);
        boolean floor = !level().getBlockState(nest.below()).getCollisionShape(level(), nest.below()).isEmpty(); // (in the last leap it is up there already, and nothing put under it: 33 leaps on the spot, and then the dragon)
        if (!floor || off > 0.6 || Math.abs(self.getY() - nest.getY()) > 0.6) {
            note = "up to a crystal at " + crystal.blockPosition().toShortString();
            if (floor && off < 1.2 && Math.abs(self.getY() - nest.getY()) < 0.6) {
                motor.movePrecisely(middle);
            } else if (trek.to(nest, 0.5) == Trek.Status.FAILED) {
                stands++; // from another side
                nest = null;
            }
            return true;
        }
        note = "at the crystal at " + crystal.blockPosition().toShortString();
        if (walls(false)) {
            return true;
        }
        motor.stop();
        centre();
        for (int i = 1; i <= 2; i++) { // (the cage of it)
            BlockPos bar = nest.above().relative(window, i);
            if (!level().getBlockState(bar).getCollisionShape(level(), bar).isEmpty()) {
                Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(bar)));
                motor.mine(bar);
                return true;
            }
        }
        if (self.getHealth() < self.getMaxHealth() * 0.95f && canHeal()) {
            eat();
            return true;
        }
        motor.lookAt(crystal.getBoundingBox().getCenter());
        if (motor.canHit(crystal)) {
            self.attack(crystal);
            self.swing(InteractionHand.MAIN_HAND);
            crystalsShot++;
        }
        return true;
    }

    private boolean mending;
    private boolean ashore;
    /** The crystal in hand and the ticks spent on it; those in cages, that no arrow gets at, are left. */
    @Nullable
    private EndCrystal aimed;
    private int aimedTicks;
    /** Where we shoot at it from, how many such places were tried, whether in a high arc, and the ticks the way was blocked. */
    @Nullable
    private EndCrystal standFor;
    @Nullable
    private BlockPos stand;
    private int stands;
    private boolean lob;
    private int blockedShots;
    private final java.util.Set<java.util.UUID> caged = new java.util.HashSet<>();

    private boolean dragonTick(long now) {
        // its breath lies about in clouds: out of them before anything else (home through the fountain too, where the last of it lies)
        for (var cloud : level().getEntitiesOfClass(net.minecraft.world.entity.AreaEffectCloud.class, self.getBoundingBox().inflate(6), e -> true)) {
            if (Motor.horizontalDistance(cloud.position(), self.position()) < cloud.getRadius() + 1.5) {
                note = "out of the dragon's breath";
                if (stand != null && Motor.horizontalDistance(cloud.position(), Vec3.atBottomCenterOf(stand)) < cloud.getRadius() + 1.5) {
                    stand = null; // (it lies there for half a minute: soak, in and out of it)
                    stands++;
                }
                stopDrawing();
                trek.reset();
                motor.sprint(true);
                motor.moveAwayFrom(cloud.position());
                return true;
            }
        }
        EnderDragon dragon = nearest(new ArrayList<>(level().getDragons()));
        boolean slain = level().getDragonFight() != null && level().getDragonFight().hasPreviouslyKilledDragon();
        if (dragon == null && slain || dragon != null && dragon.isDeadOrDying()) {
            if (slain && !self.getCloneBrain().hasFlag(DRAGON_FLAG)) {
                self.getCloneBrain().setFlag(DRAGON_FLAG);
                com.rlclones.RLClones.LOGGER.info("QUEST {} the dragon is dead", self.getGameProfile().getName());
            }
            return leaveEnd(now);
        }
        if (fendsOff()) {
            stopDrawing();
            return true;
        }
        var foe = nearest(level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, self.getBoundingBox().inflate(4), e -> e.isAlive() && e.getTarget() == self));
        if (foe != null) {
            note = "keeps off " + foe.getType().toShortString();
            stopDrawing();
            motor.lookAt(foe);
            if (motor.swordReady() && motor.withinReach(foe) && motor.canHit(foe)) {
                motor.attack(foe);
            }
            return true;
        }
        if (self.getHealth() < self.getMaxHealth() * (mending ? 0.95f : 0.6f) && FoodAid.foodItems(self) > 0) {
            mending = true;
            note = "eats and mends";
            stopDrawing();
            motor.stop();
            if (eat() || self.getFoodData().getFoodLevel() >= 18) {
                return true;
            }
        }
        mending = false;
        // the arrival platform hangs in the void: over to the island first
        double out = Math.sqrt(self.getX() * self.getX() + self.getZ() * self.getZ());
        ashore = self.getY() >= 55 && out <= (ashore ? 76 : 60) || out <= 20; // (the way round a tower leaves the sixty for a few steps: soak, to and fro there for thousands of ticks)
        if (!ashore) {
            note = "over to the island";
            for (ClonePlayer c : party()) {
                Endgame e = c == self || c.controller() == null ? this : c.controller().endgame();
                double gone = Math.sqrt(c.getX() * c.getX() + c.getZ() * c.getZ());
                if (e != this && !e.ashore && c.distanceTo(self) < 4 && (gone < out || gone == out && c.getId() < self.getId())) { // one after the other over the same bridge (soak: sixteen building at once on the platform took 5000 ticks to get off it, one alone 280)
                    note = "over to the island after " + c.getGameProfile().getName();
                    motor.stop();
                    return true;
                }
            }
            BlockPos to = BlockPos.containing(self.getX() * 54 / Math.max(1, out), 60, self.getZ() * 54 / Math.max(1, out));
            BlockPos top = level().getChunkSource().getChunkNow(to.getX() >> 4, to.getZ() >> 4) == null ? to : level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, to);
            return trek.to(top.getY() > 40 ? top : to, 5) != Trek.Status.FAILED || rest(now, 40, "no way to the island");
        }
        if (dragon == null) {
            motor.stop();
            return true; // (the fight begins when somebody is seen on the island)
        }
        boolean bow = slotOf(Items.BOW) >= 0 && (count(Items.ARROW) > 0 || count(Items.SPECTRAL_ARROW) > 0);
        EndCrystal crystal = !bow ? null : standFor != null && standFor.isAlive() && !caged.contains(standFor.getUUID()) ? standFor
                : nearest(level().getEntitiesOfClass(EndCrystal.class, new AABB(-64, 0, -64, 64, 200, 64), e -> e.isAlive() && e.getY() > 70 && !caged.contains(e.getUUID())));
        EndCrystal climb = bow ? null : byHand();
        if (dragon.getPhaseManager().getCurrentPhase().isSitting() && (crystal == null && climb == null || dragon.distanceTo(self) < 16)) { // (it is healed as long as there are crystals: no run across the island for that)
            note = "the dragon sits";
            EnderDragonPart part = null;
            for (EnderDragonPart e : dragon.getSubEntities()) {
                if (part == null || gap(e) < gap(part) - (e == dragon.head ? 1.5 : 0)) {
                    part = e;
                }
            }
            if (part != null && gap(part) <= self.getEntityReach()) {
                stopDrawing();
                motor.stop();
                motor.lookAt(part.getBoundingBox().getCenter());
                if (motor.swordReady()) {
                    self.attack(part);
                    self.swing(InteractionHand.MAIN_HAND);
                }
                return true;
            }
            stopDrawing();
            Vec3 to = part == null ? dragon.position() : part.position();
            motor.navigate(new Vec3(to.x, self.getY(), to.z), 1.5, true);
            return true;
        }
        if (climb != null) {
            return climbsTo(climb, now);
        }
        if (crystal == null && comesDown()) {
            return true;
        }
        if (crystal != null) {
            note = "a crystal at " + crystal.blockPosition().toShortString();
            aimedTicks = crystal == aimed ? aimedTicks + 1 : 0;
            aimed = crystal;
            if (aimedTicks > 900) {
                caged.add(crystal.getUUID());
            }
            if (crystal != standFor) {
                standFor = crystal;
                stand = null;
                stands = 0;
                lob = false;
                blockedShots = 0;
            }
            if (blockedShots > 30) { // the rim of the tower is in the way: over it in a high arc, else from somewhere else
                blockedShots = 0;
                lob = !lob;
                if (!lob) {
                    stand = null;
                    stands++;
                }
            }
            if (stand == null) {
                Vec3 off = self.position().subtract(crystal.position()).multiply(1, 0, 1).normalize().yRot(stands * 0.9f).scale(new double[]{26, 38, 18, 50}[stands % 4]);
                if (stands == 0 && out < 56 && Motor.horizontalDistance(self.position(), crystal.position()) < 45) {
                    stand = self.blockPosition();
                } else {
                    BlockPos to = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(crystal.position().add(off)));
                    if (to.getY() < 45 || to.getY() > 72 || to.distSqr(new BlockPos(0, to.getY(), 0)) > 56 * 56) {
                        stands++; // the void, the top of another tower, or the rim (soak: to it and back "over to the island" for 2000 ticks)
                        return true;
                    }
                    stand = to;
                }
            }
            if (Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(stand)) > 4) {
                stopDrawing();
                if (trek.to(stand, 3) == Trek.Status.FAILED) {
                    stand = null;
                    stands++;
                }
                return true;
            }
            return shoot(crystal, now);
        }
        if (bow && dragon.distanceTo(self) < 70 && self.hasLineOfSight(dragon)) {
            note = "shoots at the dragon";
            return shoot(dragon.head, now);
        }
        // near the fountain, where it comes down to sit
        note = "waits for the dragon to come down";
        stopDrawing();
        if (out > 12 || out < 6) {
            Vec3 at = out < 1 ? new Vec3(9, 0, 0) : new Vec3(self.getX() * 9 / out, 0, self.getZ() * 9 / out);
            BlockPos to = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(at));
            return trek.to(to, 2.5) != Trek.Status.FAILED || rest(now, 40, "no way to the fountain");
        }
        motor.stop();
        motor.lookAt(dragon.position());
        return true;
    }

    /** A bite, so that wounds close (they do from eighteen on). */
    private boolean eat() {
        int food = Equipment.bestFoodSlot(self);
        boolean left = food < 0 && FoodAid.goodFood(self.getOffhandItem());
        if (food < 0 && !left || self.getFoodData().getFoodLevel() > (self.getHealth() < self.getMaxHealth() * 0.5f && self.getFoodData().getSaturationLevel() <= 0 ? 19 : 17)) { // (the food has to last)
            return false;
        }
        if (self.isUsingItem() && !self.getUseItem().isEdible()) {
            self.stopUsingItem(); // (the shield)
        }
        if (!self.isUsingItem()) {
            if (left) {
                motor.useHeldItem(InteractionHand.OFF_HAND);
            } else {
                Equipment.select(self, food);
                motor.useHeldItem(InteractionHand.MAIN_HAND);
            }
        }
        return true;
    }

    /** Room in the bag for what we came for: of rock, netherrack and the like three stacks are enough. */
    private void tidyBag() {
        var inv = self.getInventory();
        if (inv.items.stream().filter(ItemStack::isEmpty).count() > 4) {
            return;
        }
        int kept = 0;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.is(Items.GRAVEL) || s.is(Items.SOUL_SAND) || s.is(Items.SOUL_SOIL) || s.is(Items.MAGMA_BLOCK) || Equipment.isPillarBlock(s) && !s.is(net.minecraft.tags.ItemTags.LOGS)
                    && !s.is(net.minecraft.tags.ItemTags.PLANKS) && !s.is(Items.OBSIDIAN) && !s.is(Items.CRAFTING_TABLE) && ++kept > 3) {
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
    }

    /** Netherrack to build with, from the walls round about. */
    private boolean moreBlocks() {
        long now = level().getGameTime();
        boolean end = level().dimension() == Level.END; // (up a tower and four walls at the top of it, of what the dragon does not fly through: the ground beside us)
        int have = end ? count(Items.END_STONE) : blocks();
        if (have >= (end ? gathering ? 110 : 70 : gathering ? 64 : 20) || !self.onGround() || now < quarryRest) {
            gathering = false;
            return false;
        }
        if (!gathering || have > quarried) {
            quarried = have;
            quarrySince = now;
        } else if (now - quarrySince > 400) {
            quarryRest = now + 2400; // nothing comes of it here
            trek.reset();
        }
        gathering = true;
        BlockPos feet = self.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-3, end ? -1 : 0, -3), feet.offset(3, 2, 3))) {
            if ((level().getBlockState(p).is(end ? Blocks.END_STONE : Blocks.NETHERRACK) || !end && level().getBlockState(p).is(Blocks.NETHER_BRICKS) /* (in a fortress there is nothing else) */) && !(p.getX() == feet.getX() && p.getZ() == feet.getZ()) && !stubborn.containsKey(p)) {
                boolean wet = false;
                for (Direction d : Direction.values()) {
                    wet |= !level().getFluidState(p.relative(d)).isEmpty();
                }
                if (wet) {
                    continue;
                }
                note = "digs for blocks to build with (" + motor.mineDebug() + ", " + (p.getX() - feet.getX()) + " " + (p.getY() - feet.getY()) + " " + (p.getZ() - feet.getZ()) + ")";
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(p)));
                motor.mine(p);
                if (!p.equals(quarry)) {
                    quarry = p.immutable();
                    quarryTicks = 0;
                }
                if (++quarryTicks > 40) {
                    stubborn.put(quarry, 40); // out of reach, or behind something
                }
                return true;
            }
        }
        gathering = false;
        return false;
    }

    private boolean gathering;
    @Nullable
    private BlockPos quarry;
    private int quarryTicks;
    private int quarried;
    private long quarrySince;
    private long quarryRest;

    private double gap(Entity e) {
        Vec3 from = self.getEyePosition();
        return from.distanceTo(Motor.closestPoint(e.getBoundingBox(), from));
    }

    private void stopDrawing() {
        if (self.isUsingItem() && self.getUseItem().is(Items.BOW)) {
            self.stopUsingItem();
        }
        draw = 0;
    }

    private boolean shoot(Entity at, long now) {
        motor.stop();
        Equipment.select(self, slotOf(Items.BOW));
        boolean crystal = at instanceof EndCrystal;
        // iron bars all round it: no way in but from above between those of the lid, for a shot half drawn that comes down steeply (one in two hits, from 6 to 30 blocks off)
        boolean cage = crystal && level().getBlockState(at.blockPosition().offset(2, 0, 0)).is(Blocks.IRON_BARS);
        int pull = cage ? 15 : 20;
        var aim = self.controller().rangedBow().aim(at, pull, cage || crystal && lob, now);
        if (aim == null && crystal) {
            blockedShots += 10;
            return true;
        }
        if (aim == null) {
            if (stage == Stage.RODS && nest != null && ++vain >= 40 && openUp(vain)) {
                return true;
            }
            stopDrawing();
            motor.moveToward(at.position());
            return true;
        }
        motor.lookAngles(aim.yaw(), aim.pitch());
        if (!self.isUsingItem()) {
            motor.useHeldItem(InteractionHand.MAIN_HAND);
            draw = 0;
        } else if (cage && self.getTicksUsingItem() > pull) {
            stopDrawing(); // (had not turned there in time: once more)
        } else if ((cage ? self.getTicksUsingItem() == pull : ++draw >= 22) && Math.abs(net.minecraft.util.Mth.wrapDegrees(self.getYRot() - aim.yaw())) < 2 && Math.abs(self.getXRot() - aim.pitch()) < 2) {
            if (crystal && !cage && !self.controller().rangedBow().safe(at, 20)) {
                blockedShots++;
                return true;
            }
            self.releaseUsingItem();
            draw = 0;
            vain = 0;
            crystalsShot += crystal ? 1 : 0;
        }
        return true;
    }

    /** The dragon is dead: home by the fountain. */
    private boolean leaveEnd(long now) {
        note = "home through the fountain";
        BlockPos p = null;
        for (BlockPos q : BlockPos.betweenClosed(-3, 50, -3, 3, 80, 3)) {
            if (level().getBlockState(q).is(Blocks.END_PORTAL) && (p == null || q.distSqr(self.blockPosition()) < p.distSqr(self.blockPosition()))) {
                p = q.immutable();
            }
        }
        if (p == null) {
            return rest(now, 200, "the way home is not open");
        }
        if (Motor.horizontalDistance(self.position(), Vec3.atCenterOf(p)) > 2.2 || Math.abs(self.getY() - p.getY()) > 2.5) {
            return trek.to(p.above(), 2) != Trek.Status.FAILED || rest(now, 200, "no way to the fountain");
        }
        motor.dare();
        motor.moveToward(Vec3.atCenterOf(p));
        if (self.horizontalCollision) {
            motor.jump();
        }
        return true;
    }
}
