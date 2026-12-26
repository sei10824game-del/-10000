package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.clone.Bases;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * With nothing left to do on the surface and no full iron gear yet: dig a staircase down towards the iron levels
 * (a 1-wide stair, three blocks cleared per step, torches from the lighting reflex). Staircases are recorded with
 * the bases, so a clone that finds one already started walks down it and carries on digging from its bottom.
 */
public final class StairMining {
    public enum Status {WORKING, DONE, FAILED}

    private final ClonePlayer self;
    private final Motor motor;
    @Nullable
    private Bases.Staircase stairs;
    private int stage;
    private int ticks;
    private int stuck;
    private BlockPos lastFeet;
    /** Progress in the current stage (best value so far, when it was reached): no progress for long = the staircase is given up. */
    private int bestMetric = Integer.MIN_VALUE;
    private int progressTick;
    /** Staircases this clone failed to follow: not used again before the game time given. */
    private final java.util.Map<BlockPos, Long> avoid = new java.util.HashMap<>();
    public int abandoned;
    public int giveUps;
    /** Cells of level tunnel dug at the target depth, all in all (plan.md P-05). */
    public int tunnelDug;
    /** Where there was no way to dig down (a base's blocks all around, a slab of bedrock...) and until when: not tried again nearby. */
    @Nullable
    private BlockPos noWayAt;
    private long noWayUntil;
    /** Leaving the tunnel (hungry, hurt): up the stairs to the top, where there is food and daylight. */
    private boolean ascending;
    private static final int TUNNEL_CAP = 160;
    private static final int TURN_EVERY = 32;

    /** Dig down to here; unset (MIN_VALUE) = what the next step needs (iron: 16, diamonds: -58), see {@link Progression}. */
    public int targetY = Integer.MIN_VALUE;
    /** Tests: treat the arena (underground) as the surface. */
    public boolean assumeSurface;
    public int stepsDug;
    public int resumed;
    public String debug = "";
    /** Recent events (diagnostics, tests). */
    public String trace = "";

    /** The last events only (soak diagnostics: {@link #trace} stops filling up after the first 500 characters). */
    public String recent = "";

    /** Why staircases came to an end, by height (soak). */
    public final java.util.Map<String, Integer> ends = new java.util.TreeMap<>();

    private void ended(String why) {
        ends.merge("y" + Math.floorDiv(self.getBlockY(), 16) * 16 + " " + why.replaceAll("-?\\d+, -?\\d+, -?\\d+", "#").replaceAll("\\d+", "n"), 1, Integer::sum);
    }

    private void trace(String what) {
        if (trace.length() < 500) {
            trace += " " + what;
        }
        recent += " " + what;
        if (recent.length() > 300) {
            recent = recent.substring(recent.length() - 200);
        }
    }

    public StairMining(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    private Bases bases() {
        return Bases.get(self.getServer());
    }

    /** A full set of iron (or better) armour, an iron pickaxe and an iron sword. */
    public static boolean ironGeared(net.minecraft.world.entity.player.Player p) {
        boolean pick = false;
        boolean sword = false;
        for (ItemStack s : p.getInventory().items) {
            if (s.getItem() instanceof PickaxeItem t && t.getTier().getLevel() >= Tiers.IRON.getLevel()) {
                pick = true;
            }
            if (s.getItem() instanceof SwordItem t && t.getTier().getLevel() >= Tiers.IRON.getLevel()) {
                sword = true;
            }
        }
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            boolean ok = p.getItemBySlot(slot).getItem() instanceof ArmorItem a && a.getDefense() >= ironDefense(slot);
            for (ItemStack s : p.getInventory().items) {
                ok |= s.getItem() instanceof ArmorItem a && a.getEquipmentSlot() == slot && a.getDefense() >= ironDefense(slot);
            }
            if (!ok) {
                return false;
            }
        }
        return pick && sword;
    }

    private static int ironDefense(EquipmentSlot slot) {
        return ArmorMaterials.IRON.getDefenseForType(switch (slot) {
            case HEAD -> ArmorItem.Type.HELMET;
            case CHEST -> ArmorItem.Type.CHESTPLATE;
            case LEGS -> ArmorItem.Type.LEGGINGS;
            default -> ArmorItem.Type.BOOTS;
        });
    }

    private int pickTier() {
        int best = -1;
        for (ItemStack s : self.getInventory().items) {
            if (s.getItem() instanceof PickaxeItem t) {
                best = Math.max(best, t.getTier().getLevel());
            }
        }
        return best;
    }

    /** How deep to dig now. */
    public int target() {
        if (targetY != Integer.MIN_VALUE) {
            return targetY;
        }
        Progression.Need need = Progression.need(self);
        if (need == Progression.Need.DIAMOND && self.controller() != null && self.controller().structures().diamondY() != Integer.MIN_VALUE) {
            return self.controller().structures().diamondY(); // where a diamond ore was seen (by us or a friend)
        }
        return Progression.digTargetY(need);
    }

    /** On the surface (sky overhead), carrying a pickaxe, still missing iron or diamond gear, not deep enough yet. */
    public boolean wanted() {
        if (!Config.get(Config.ALLOW_BLOCK_BREAKING, true) || pickTier() < 0 || ironGeared(self) && !Progression.digWanted(self) || self.isInWater()) {
            return false;
        }
        if (noWayAt != null && self.level().getGameTime() < noWayUntil && self.blockPosition().distManhattan(noWayAt) <= 16) {
            return false;
        }
        boolean surface = assumeSurface || self.level().canSeeSky(self.blockPosition().above());
        Bases.Staircase known = bases().nearestStaircase(self.level().dimension(), self.position(), 64, this::usable);
        if (known != null && branchable(known)) {
            return true; // down at the depth already, iron / diamonds still to find: the tunnel goes on
        }
        return (surface || known != null) && self.getBlockY() > target();
    }

    /** At the target depth with iron / diamonds still to find and tunnel left to dig. */
    private boolean branchable(Bases.Staircase s) {
        return s.end.getY() <= target() && s.tunnelLen < TUNNEL_CAP && Progression.digWanted(self);
    }

    /** Digging is still worth it: depth to go down, or a tunnel to carry on with. */
    public boolean pending() {
        if (self.getBlockY() > target()) {
            return true;
        }
        Bases.Staircase known = bases().nearestStaircase(self.level().dimension(), self.position(), 64, this::usable);
        return known != null && branchable(known);
    }

    private boolean usable(Bases.Staircase s) {
        if (s.flooded) {
            return false;
        }
        Long t = avoid.get(s.top);
        return t == null || self.level().getGameTime() >= t;
    }

    /** Break {@code p} unless another clone is already at it (then wait: the crowd rules branch us off a new staircase if it takes long). */
    private void mineClaimed(BlockPos p) {
        if (!BlockClaims.claim(self.level(), p, self.getUUID(), self.level().getGameTime())) {
            debug = "waits: " + p.toShortString() + " is being broken by another";
            return;
        }
        if (motor.mine(p)) {
            BlockClaims.release(self.level(), p, self.getUUID());
            stuck = 0; // (standing still to dig is not being stuck: with the side lane a step takes longer than the limit, and every staircase was given up at its second step)
        }
    }

    /** Other clones about (a lone clone has no one to pass): the staircase is dug two wide. */
    private boolean wide() {
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof com.rlclones.clone.ClonePlayer && p.isAlive()) {
                return true;
            }
        }
        return false;
    }

    /** Side-lane blocks dug for room in this staircase's jams (a limit per run, so a jam does not eat the hillside). */
    private int widenedHere;

    /** Wider or taller than a player: it does not fit the one-wide, two-high hole of a stair. */
    private boolean bigBody() {
        return self.getBbWidth() > 0.8f || self.getBbHeight() > 2.0f;
    }

    /**
     * Every cell the body occupies when it stands on the step at {@code next} (its own width and height, and one block more for the head room of the
     * step down), highest first: a player's is the three cells it always was; a mutant zombie's is as many as it takes.
     */
    public java.util.List<BlockPos> bodyCells(BlockPos next) {
        double w = Math.max(0.6, self.getBbWidth());
        double h = Math.max(1.8, self.getBbHeight()) + 1.0;
        double cx = next.getX() + 0.5;
        double cz = next.getZ() + 0.5;
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(cx - w / 2 + 0.01, next.getY() + 0.01, cz - w / 2 + 0.01),
                BlockPos.containing(cx + w / 2 - 0.01, next.getY() + h - 0.01, cz + w / 2 - 0.01))) {
            out.add(p.immutable());
        }
        out.sort((a, b) -> b.getY() - a.getY());
        return out;
    }

    /** Side-lane blocks a big body took out because it could not get on (a per-staircase limit, 40). */
    private int bodyDug;

    /** A big body stuck on the way: the blocks its box would touch a little way ahead (not the floor) are dug out, one at a time. True while at it. */
    private boolean clearAhead() {
        if (bodyDug >= 40 || !self.horizontalCollision || motor.stuckCount() < 6) { // only when really pressed against a block (not when standing still to dig or wait)
            return false;
        }
        Vec3 g = motor.recentGoal();
        Vec3 d = g == null ? Vec3.ZERO : new Vec3(g.x - self.getX(), 0, g.z - self.getZ());
        if (d.lengthSqr() < 1e-4 && stairs != null) {
            d = new Vec3(stairs.dir.getStepX(), 0, stairs.dir.getStepZ());
        }
        if (d.lengthSqr() < 1e-4) {
            return false;
        }
        net.minecraft.world.phys.AABB box = self.getBoundingBox().move(d.normalize().scale(0.8)).inflate(0.05, -0.05, 0.05);
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (p.getY() < feet.getY() || !solid(p) || !diggable(p)) {
                continue;
            }
            var shape = level.getBlockState(p).getCollisionShape(level, p);
            if (shape.isEmpty() || !shape.bounds().move(p).intersects(box)) {
                continue;
            }
            motor.stop();
            Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(p)));
            bodyDug++;
            mineClaimed(p);
            return true;
        }
        return false;
    }
    /** How many lanes wide to dig: 1 for a lone clone, 2 with company, 3 (two side lanes) with four or more within 16 blocks. */
    /** How many lanes wide to dig: 1 for a lone clone, 2 with company, 3 with five others about, 4 with ten (a crowd going up and down at once). */
    private int lanes() {
        int others = 0;
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && p.isAlive() && p.distanceTo(self) < 16
                    && (c.controller().option() == com.rlclones.ai.strategy.Option.STAIRS || c.controller().option() == com.rlclones.ai.strategy.Option.SHAFT
                    || p.distanceTo(self) < 6 && self.level().players().size() < 30)) {
                others++; // (the ones digging here; in a crowd of thirty or more a crowd passing by does not widen the hole)
            }
        }
        return others == 0 ? 1 : 2; // a tidy staircase is one or two wide, whatever the crowd: the crowd is spread over more staircases (SHAFT_CAPACITY), not over a wider hole
    }

    /** Side-lane offsets (in blocks clockwise of the step; negative = the other side) for this many lanes. */
    private static final int[][] LANE_OFFSETS = {{}, {}, {1}, {1, -1}, {1, -1, 2}};

    /** Make room beside {@code at}: dig the first block of a side lane (feet, head, over the head); true = a block was taken. */
    private boolean digLane(BlockPos at, net.minecraft.core.Direction dir, int lanes) {
        for (int o : LANE_OFFSETS[lanes]) {
            BlockPos side = o > 0 ? at.relative(dir.getClockWise(), o) : at.relative(dir.getCounterClockWise(), -o);
            for (BlockPos p : new BlockPos[]{side.above(2), side.above(), side}) {
                if (solid(p) && diggable(p)) {
                    motor.stop();
                    Equipment.select(self, Equipment.bestToolSlot(self, self.level().getBlockState(p)));
                    mineClaimed(p);
                    return true;
                }
            }
        }
        return false;
    }

    /** Most clones that may be in or at one staircase at a time (its zone: within 6 blocks of the line, from the top down to 3 below the end). */
    private static final int SHAFT_CAPACITY = 5;

    /** How many other clones are in the zone of staircase {@code s} just now, whatever they are doing there (a jam is made of all of them). */
    private int occupancy(Bases.Staircase s) {
        int n = 0;
        Vec3 a = Vec3.atBottomCenterOf(s.top);
        Vec3 b = Vec3.atBottomCenterOf(s.end);
        double abx = b.x - a.x;
        double abz = b.z - a.z;
        double len2 = Math.max(1.0E-6, abx * abx + abz * abz);
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p == self || !(p instanceof com.rlclones.clone.ClonePlayer) || !p.isAlive() || p.getY() > s.top.getY() + 3 || p.getY() < s.end.getY() - 3) {
                continue;
            }
            double t = Mth.clamp(((p.getX() - a.x) * abx + (p.getZ() - a.z) * abz) / len2, 0.0, 1.0);
            double dx = p.getX() - (a.x + abx * t);
            double dz = p.getZ() - (a.z + abz * t);
            if (dx * dx + dz * dz < 36.0) {
                n++;
            }
        }
        return n;
    }

    /** A recorded staircase within 12 blocks of {@code feet} (the top or the end): a new one dug here would be its neighbour. */
    private boolean staircaseNear(BlockPos feet) {
        for (Bases.Staircase s : bases().staircases) {
            if (s.dimension == self.level().dimension() && (s.top.distSqr(feet) < 144 || s.end.distSqr(feet) < 144)) {
                return true;
            }
        }
        return false;
    }

    /** Where to start a staircase of our own: 14 to 28 blocks from every recorded top, out in the open on the surface; null when none was found. */
    @javax.annotation.Nullable
    private BlockPos freshSite() {
        ServerLevel level = self.serverLevel();
        BlockPos from = self.blockPosition();
        for (int i = 0; i < 16; i++) {
            double a = self.getRandom().nextDouble() * Math.PI * 2;
            double r = 14 + self.getRandom().nextDouble() * 14;
            int x = from.getX() + (int) Math.round(Math.cos(a) * r);
            int z = from.getZ() + (int) Math.round(Math.sin(a) * r);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                continue;
            }
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos p = new BlockPos(x, y, z);
            if (!level.getFluidState(p.below()).isEmpty() || !level.getFluidState(p).isEmpty() || Math.abs(y - from.getY()) > 12) {
                continue;
            }
            boolean clear = true;
            for (Bases.Staircase st : bases().staircases) {
                if (st.dimension == level.dimension() && (st.top.distSqr(p) < 196 || st.end.distSqr(p) < 196)) {
                    clear = false;
                    break;
                }
            }
            if (clear && bases().nearest(level.dimension(), Vec3.atCenterOf(p), 12) == null) {
                return p;
            }
        }
        return null;
    }

    /** This dig has been to a fresh site already. */
    private boolean movedOff;

    /** Where this clone walks to before it starts a staircase of its own (stage 4). */
    private BlockPos siteGoal;

    /** Other clones within 16 blocks that are digging stairs or a shaft just now. */
    private int diggersAround() {
        int n = 0;
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && p.isAlive() && p.distanceTo(self) < 16
                    && (c.controller().option() == com.rlclones.ai.strategy.Option.STAIRS || c.controller().option() == com.rlclones.ai.strategy.Option.SHAFT)) {
                n++;
            }
        }
        return n;
    }

    /** Another clone right beside us (we share a 1-wide hole and have not moved for a while): neither can pass the other. */
    private boolean crowdedHere() {
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof com.rlclones.clone.ClonePlayer && p.isAlive() && p.distanceTo(self) < (bigBody() ? self.getBbWidth() + 1.2 + p.getBbWidth() * 0.5 : 1.6)) {
                return true;
            }
        }
        return false;
    }

    /** Two or more other clones close about the top of the staircase we are making for, and we are not on it yet: a queue. */
    private boolean queueAtTop() {
        Bases.Staircase s = stairs;
        if (s == null || self.blockPosition().distManhattan(s.top) <= 1) {
            return false;
        }
        int others = 0;
        for (net.minecraft.world.entity.player.Player p : self.level().players()) {
            if (p != self && p instanceof com.rlclones.clone.ClonePlayer && p.isAlive() && p.blockPosition().distManhattan(s.top) <= 5 && p.blockPosition().distManhattan(self.blockPosition()) <= 6) {
                others++;
            }
        }
        return others >= 2;
    }

    /** Staircases branched off because the hole was crowded (tests, soak). */
    public int branches;

    /** Staircases with their top or bottom within {@code radius} of {@code pos} are left alone until {@code until} (a pit we keep falling into). */
    public void avoidNear(BlockPos pos, int radius, long until) {
        for (Bases.Staircase s : bases().staircases) {
            if (s.dimension == self.level().dimension() && (s.top.distManhattan(pos) <= radius || s.end.distManhattan(pos) <= radius)) {
                avoid.put(s.top, until);
            }
        }
    }

    private void toStage(int n) {
        stage = n;
        bestMetric = Integer.MIN_VALUE;
        progressTick = ticks;
    }

    private void progress(int metric) {
        if (metric > bestMetric) {
            bestMetric = metric;
            progressTick = ticks;
        }
    }

    private boolean stalled(int limit) {
        return ticks - progressTick > limit;
    }

    /** The staircase could not be followed: avoid it for a long while; the second failure gives it up for everybody. */
    private Status failStairs(String why) {
        debug = why;
        trace("fail:" + why);
        ended(why);
        giveUps++;
        Bases.Staircase s = stairs;
        if (s != null) {
            avoid.put(s.top, self.level().getGameTime() + 12000);
            if (++s.failures >= 2) {
                s.finished = true;
                bases().setDirty();
            }
        }
        if (ascending && !digUp && beginDigUp()) {
            debug = why + ": digging up instead"; // the way up is cut / blocked: through the rock to the open
            return Status.WORKING;
        }
        return Status.FAILED;
    }

    /** Off the line of the staircase (fallen, pushed): leave it and dig a new one from where we stand. */
    private void abandonStairs(String why, boolean broken) {
        BlockPos feet = self.blockPosition();
        debug = "abandon " + why + " at " + feet.toShortString();
        trace("abandon:" + why);
        ended("abandoned " + why);
        abandoned++;
        Bases.Staircase s = stairs;
        if (s != null) {
            avoid.put(s.top, self.level().getGameTime() + 12000);
            if (broken || ++s.failures >= 2) {
                s.finished = true;
                bases().setDirty();
            }
        }
        stairs = null;
        toStage(2);
    }

    /** How often this descent left the steps. */
    private int offSteps;

    public void begin() {
        offSteps = 0;
        movedOff = false;
        trace("begin@" + self.blockPosition().toShortString());
        stairs = bases().nearestStaircase(self.level().dimension(), self.position(), 64, this::usable);
        siteGoal = null;
        if (stairs != null && !onStairs(self.blockPosition()) && occupancy(stairs) >= SHAFT_CAPACITY) {
            // this shaft is full (a crowd packed head to toe in one hole: nobody digs, they cram): another one with room, else a staircase of our own
            Bases.Staircase roomy = bases().nearestStaircase(self.level().dimension(), self.position(), 64, x -> usable(x) && occupancy(x) < SHAFT_CAPACITY);
            if (roomy != null) {
                stairs = roomy;
            } else {
                stairs = null;
            }
        }
        if (stairs == null && self.level().players().size() >= 8 && self.level().canSeeSky(self.blockPosition().above()) && staircaseNear(self.blockPosition())) {
            siteGoal = freshSite(); // not beside the others (the pits and caverns of a crowd digging side by side): out to open ground first
        }
        int first = stairs == null ? (siteGoal != null ? 4 : 2) : 0; // 0: walk to the top of a known staircase, 1: down it, 2: dig, 4: out to a site of our own first
        if (stairs != null) {
            resumed++;
            BlockPos feet = self.blockPosition();
            if (feet.distManhattan(stairs.end) <= 2) {
                first = 2; // already down at the bottom
            } else if (feet.distManhattan(stairs.top) <= 2 || onStairs(feet)) {
                first = 1;
            }
            if (stairs.end.getY() <= target() && stairs.tunnelEnd != null && feet.distManhattan(stairs.tunnelEnd) <= 3) {
                first = 3; // down in the tunnel already
            }
            debug = "resume " + stairs.top.toShortString() + " -> " + stairs.end.toShortString() + " from stage " + first;
        }
        ticks = 0;
        ascending = false;
        digUp = false;
        toStage(first);
        stuck = 0;
        lastFeet = self.blockPosition();
        motor.resetStuck();
    }

    /** Water at our feet / head, or in the next steps down the staircase. */
    private boolean waterOnTheWay(BlockPos feet, Bases.Staircase s) {
        ServerLevel level = self.serverLevel();
        for (int i = 0; i <= 3; i++) {
            BlockPos step = i == 0 ? feet : feet.relative(s.dir, i).below(i);
            for (BlockPos p : new BlockPos[]{step, step.above()}) {
                if (level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Underground and hungry with nothing to eat: walk up the nearest known staircase to its top (false = none known). */
    public boolean beginAscent() {
        Bases.Staircase s = bases().exitStaircase(self.serverLevel(), self.position(), 160, this::usable); // (the one whose top is nearest the open sky, not a branch inside the shaft; not one that has just failed: dig up instead)
        if (s == null) {
            return false;
        }
        stairs = s;
        ticks = 0;
        ascending = true;
        toStage(0);
        stuck = 0;
        lastFeet = self.blockPosition();
        motor.resetStuck();
        debug = "nothing for us down here: up to " + s.top.toShortString();
        return true;
    }

    /** No staircase to go up (a fall into a cave...): a way is dug up through the rock, one step up and one forward at a time. */
    private boolean digUp;
    private Direction upDir = Direction.NORTH;
    private int upStuck;

    /** Underground with no staircase known: dig up and out (needs a pickaxe; false = cannot). */
    public boolean beginDigUp() {
        if (pickTier() < 0 || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return false;
        }
        stairs = null;
        digUp = true;
        ascending = true;
        upDir = self.getDirection();
        upStuck = 0;
        ticks = 0;
        stuck = 0;
        lastFeet = self.blockPosition();
        motor.resetStuck();
        debug = "no staircase known: digging up";
        return true;
    }

    /** The step being hopped onto. */
    private BlockPos upStep;

    private Status digUpTick() {
        ServerLevel level = self.serverLevel();
        BlockPos feet = self.blockPosition();
        if (level.canSeeSky(feet.above()) && level.getBlockState(feet.above(2)).isAir() || ticks > 2400) {
            digUp = false;
            ascending = false;
            debug = "dug up to the open";
            return Status.DONE; // out in the open again: food, rest
        }
        if (!self.onGround() && !self.isInWater() && !self.onClimbable()) {
            // in the middle of the hop up: on to the step chosen from the ground. (Judged from up here the step itself is air in front, "a gap": it turned
            // at every hop, and hopped on the spot for the rest of the soak.)
            if (upStep != null) {
                motor.moveToward(Vec3.atBottomCenterOf(upStep));
            }
            return Status.WORKING;
        }
        upStep = null;
        if (feet.equals(lastFeet)) {
            upStuck++;
        } else {
            upStuck = 0;
            lastFeet = feet;
        }
        if (upStuck > 120) { // not getting anywhere this way (water, hard rock): another side
            upDir = upDir.getClockWise();
            upStuck = 0;
            motor.resetStuck();
        }
        BlockPos fwd = feet.relative(upDir);
        for (BlockPos p : new BlockPos[]{feet.above(2), fwd.above(), fwd.above(2)}) {
            if (solid(p)) {
                if (!diggable(p)) {
                    upDir = upDir.getClockWise();
                    return Status.WORKING;
                }
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(p)));
                mineClaimed(p);
                return Status.WORKING;
            }
        }
        if (!solid(fwd)) { // (a gap in front: nothing to step up on: the floor is put right or the way turns)
            upDir = upDir.getClockWise();
            return Status.WORKING;
        }
        upStep = fwd.above();
        motor.moveToward(Vec3.atBottomCenterOf(upStep));
        return Status.WORKING;
    }

    /** Which step of the staircase we stand on (0 = the top), -1 if none. */
    private int stepIndex(BlockPos feet) {
        Bases.Staircase s = stairs;
        if (s == null) {
            return -1;
        }
        int best = -1;
        for (int i = 0; i <= s.steps(); i++) {
            BlockPos step = s.top.relative(s.dir, i).below(i);
            if (step.getX() == feet.getX() && step.getZ() == feet.getZ() && Math.abs(step.getY() - feet.getY()) <= 1) {
                best = i;
            }
        }
        return best;
    }

    /** Standing somewhere on the steps between the top and the bottom. */
    private boolean onStairs(BlockPos feet) {
        Bases.Staircase s = stairs;
        if (s == null) {
            return false;
        }
        for (int i = 0; i <= s.steps(); i++) {
            if (s.top.relative(s.dir, i).below(i).distManhattan(feet) <= 1) {
                return true;
            }
        }
        return false;
    }

    /** The cell we are putting a block into to make a two-high step climbable, and how long we have been at it. */
    private BlockPos stepFix;
    private int stepFixTicks;
    /** Two-high steps mended (tests). */
    public int stepsFixed;

    /**
     * Going up and a wall two blocks high is in the way (the floor beyond it is two higher than ours): nobody can jump that. The cell we stand in gets a
     * block - we step back, lay it there - and the wall is one block high from its top. True while at it.
     */
    private boolean fixHighStep(BlockPos feet, Bases.Staircase s) {
        net.minecraft.core.Direction toTop = net.minecraft.core.Direction.getNearest(s.top.getX() - feet.getX(), 0, s.top.getZ() - feet.getZ());
        if (stepFix == null) {
            BlockPos ahead = feet.relative(toTop);
            if (!solid(ahead) || !solid(ahead.above()) || solid(ahead.above(2)) || solid(feet.above(2)) || Equipment.pillarBlockSlot(self) < 0
                    || !Config.get(Config.ALLOW_BLOCK_PLACING, true)) {
                return false; // not a two-high step (or nothing to build it with)
            }
            stepFix = feet.immutable();
            stepFixTicks = 0;
        }
        if (++stepFixTicks > 120) {
            stepFix = null;
            return false;
        }
        BlockPos back = stepFix.relative(toTop.getOpposite());
        if (self.blockPosition().equals(stepFix) || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(stepFix)) < 0.9) {
            if (solid(back) || !solid(back.below())) {
                stepFix = null;
                return false; // nowhere to step back to
            }
            motor.moveToward(Vec3.atBottomCenterOf(back)); // one step back, out of the cell
            return true;
        }
        Equipment.select(self, Equipment.pillarBlockSlot(self));
        if (motor.placeBlockAt(stepFix)) {
            stepsFixed++;
            stepFix = null;
            motor.resetStuck();
        }
        return true;
    }

    /** Steps mended: blocks that fell / were put into the way of a staircase and were dug out again (tests, soak). */
    public int stepsMended;
    private BlockPos mending;

    /**
     * Gravel / dirt / a placed block sits in the way of the stairs (the roof came down, somebody built there): the first solid one of the cells the next
     * step needs is dug out. {@code down}: the step below; else the one above (the way up to the top). True while at it.
     */
    private boolean mendWay(BlockPos feet, Bases.Staircase s, boolean down) {
        Direction fwd = down ? s.dir : s.dir.getOpposite();
        BlockPos next = feet.relative(fwd);
        BlockPos[] cells = down
                ? new BlockPos[]{next, next.above(), next.below(), next.below().above()}
                : new BlockPos[]{feet.above(2), next.above(), next.above(2)};
        if (mending == null || !solid(mending)) {
            mending = null;
            for (BlockPos c : cells) {
                if ((down || !bases().isStairTread(self.level().dimension(),c)) && solid(c) && diggable(c) && (!self.serverLevel().getBlockState(c).requiresCorrectToolForDrops() || Equipment.bestToolSlot(self, self.serverLevel().getBlockState(c)) >= 0)) {
                    mending = c.immutable();
                    break;
                }
            }
            if (mending == null) {
                return false;
            }
        }
        Equipment.select(self, Equipment.bestToolSlot(self, self.serverLevel().getBlockState(mending)));
        motor.stop();
        if (motor.mine(mending)) {
            stepsMended++;
            mending = null;
            motor.resetStuck();
            stuck = 0;
        }
        return true;
    }

    private boolean solid(BlockPos p) {
        ServerLevel level = self.serverLevel();
        return level.getFluidState(p).isEmpty() && !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** Safe to dig out: breakable, no liquid next to it, nobody's base. */
    private boolean diggable(BlockPos p) {
        ServerLevel level = self.serverLevel();
        if (Motor.leftAlone(p, level.getGameTime())) {
            return false; // a block a player put down (a step): not for the stair work to take out
        }
        BlockState st = level.getBlockState(p);
        if (!st.getFluidState().isEmpty()) {
            return false;
        }
        if (!st.isAir()) {
            float h = st.getDestroySpeed(level, p);
            if (h < 0 || h >= 50 || st.hasBlockEntity() || !Equipment.canHarvest(self, st) && h > 2.0f) {
                return false;
            }
        }
        for (Direction f : Direction.values()) {
            if (!level.getFluidState(p.relative(f)).isEmpty()) {
                return false; // water or lava behind it
            }
        }
        if (level.getBlockState(p.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock) {
            return false; // gravel / sand above it would pour into the cleared space and shut the stair behind us
        }
        return bases().nearest(level.dimension(), Vec3.atCenterOf(p), 8) == null;
    }

    /** What keeps this block from being dug out (soak). */
    private String whyNot(BlockPos p) {
        ServerLevel level = self.serverLevel();
        BlockState st = level.getBlockState(p);
        for (Direction f : Direction.values()) {
            if (!level.getFluidState(p.relative(f)).isEmpty()) {
                return level.getFluidState(p.relative(f)).is(net.minecraft.tags.FluidTags.LAVA) ? "lava" : "water";
            }
        }
        return level.getBlockState(p.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock ? "falling block above"
                : Motor.leftAlone(p, level.getGameTime()) ? "a block a player put there"
                : bases().nearest(level.dimension(), Vec3.atCenterOf(p), 8) != null ? "a base" : st.getBlock().toString();
    }

    /** Tests: could this block be dug out for the stairs / tunnel? */
    public boolean canDigOut(BlockPos p) {
        return diggable(p);
    }

    public Status tick() {
        motor.stairWork = true; // (the stair work itself may dig where an old staircase lies: it is the others that must leave the treads alone)
        try {
            return tickInner();
        } finally {
            motor.stairWork = false;
        }
    }

    private Status tickInner() {
        if (digUp) {
            ticks++;
            return digUpTick();
        }
        if (++ticks > 3000) {
            return stage < 2 && stairs != null ? failStairs("timed out in stage " + stage) : Status.DONE;
        }
        BlockPos feet = self.blockPosition();
        if(stairs!=null&&!ascending) {
            String reason=MiningSafety.returnReason(self,stairs.top.getY()-feet.getY());
            if(!reason.isEmpty()){self.controller().prepareMiningReturn(reason);ascending=true;toStage(0);debug="return supplies: "+reason;}
        }
        if(stairs!=null) {
            if(ticks%20==0 || motor.stuckCount()>0 && ticks%10==0)self.controller().scanTreads();
            if(!motor.repairs.isEmpty()&&self.controller().repairTreads(self.level().getGameTime()))return Status.WORKING;
        }
        if (feet.equals(lastFeet)) {
            stuck++;
        } else {
            stuck = 0;
            lastFeet = feet;
        }
        if (stuck > 12 && bigBody() && !digUp && clearAhead()) {
            debug = "big body stuck at " + feet.toShortString() + ": digging room"; // its own size, not a player's
            return Status.WORKING;
        }
        if (stairs != null && !stairs.flooded && ticks % 5 == 0 && waterOnTheWay(feet, stairs)) {
            stairs.flooded = true; // water in the stairs: nobody goes down them (and the crowd in them comes up)
            bases().setDirty();
            debug = "water in the staircase at " + feet.toShortString() + ": up and out";
            if (!ascending) {
                ascending = true;
                toStage(0);
                motor.resetStuck();
                stuck = 0;
            }
        }
        if (stuck > 20 && ticks % 4 == 0) {
            // an empty boat / minecart left in the hole is in the way (it neither lets us pass nor takes a block laid in its cell): break it up
            for (net.minecraft.world.entity.Entity e : self.level().getEntities(self, self.getBoundingBox().inflate(2.5, 1.5, 2.5),
                    x -> (x instanceof net.minecraft.world.entity.vehicle.Boat || x instanceof net.minecraft.world.entity.vehicle.AbstractMinecart) && x.isAlive() && x.getPassengers().isEmpty())) {
                motor.stop();
                motor.lookAt(e.getBoundingBox().getCenter());
                motor.attack(e);
                debug = "breaking a " + e.getType().getDescriptionId() + " in the way";
                return Status.WORKING;
            }
        }
        if (stuck > 40 && stairs != null && stage == 0 && queueAtTop()) {
            // a queue at the top of one staircase (the shared dig site draws everybody to it): a new staircase here, beside the others, instead of waiting in line
            debug = "queue at the top: a new staircase from " + feet.toShortString();
            trace("queue-branch@" + feet.toShortString());
            stairs = null;
            branches++;
            toStage(2);
            stuck = 0;
            motor.resetStuck();
            return Status.WORKING;
        }
        if (stuck > 15 && stairs != null && crowdedHere() && widenedHere < 4 && digLane(feet, stairs.dir, 2)) {
            widenedHere++; // jammed with another clone in the hole: make room beside us rather than wait (the staircase is widened where it is narrow)
            debug = "crowded at " + feet.toShortString() + ": widening";
            return Status.WORKING;
        }
        if (stuck > 60 && stairs != null && crowdedHere()) {
            // pushed against another digger in the hole and not getting anywhere: a new staircase from right here (the old one stays for the others)
            debug = "crowded at " + feet.toShortString() + ": a new staircase from here";
            trace("branch@" + feet.toShortString());
            stairs = null;
            branches++;
            toStage(2);
            stuck = 0;
            motor.resetStuck();
            return Status.WORKING;
        }
        if (ticks % 100 == 1) {
            trace("s" + stage + "@" + feet.toShortString() + (stage == 0 ? " " + motor.mineDebug.length() + "/" + motor.stuckCount() : ""));
        }
        switch (stage) {
            case 0 -> {
                Bases.Staircase s = stairs;
                if (s == null) {
                    toStage(2);
                    return Status.WORKING;
                }
                progress(-feet.distManhattan(s.top));
                if (stalled(300)) {
                    return failStairs("no nearer the top " + s.top.toShortString() + " from " + feet.toShortString());
                }
                boolean navigated = motor.navigate(Vec3.atBottomCenterOf(s.top), 1.0, false);
                if (ascending ? navigated || feet.distManhattan(s.top) <= 2 : navigated || stepIndex(feet) >= 0) {
                    if (ascending) {
                        ascending = false;
                        debug = "back at the top " + s.top.toShortString();
                        if (!self.level().canSeeSky(feet.above()) && self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, feet.getX(), feet.getZ()) - feet.getY() > 8) {
                            avoid.put(s.top, self.level().getGameTime() + 1200); // the top of a branch inside the shaft: still deep down; on to the next way up
                            if (beginAscent()) {
                                return Status.WORKING;
                            }
                        }
                        return Status.DONE; // up in the open again: food, rest
                    }
                    toStage(1);
                    motor.resetStuck();
                } else if (motor.stuckCount() > 2 && mendWay(feet, s, false)) {
                    return Status.WORKING; // fallen gravel / a block in the way up: dug out
                } else if (motor.stuckCount() > 3 && fixHighStep(feet, s)) {
                    return Status.WORKING; // a step two high on the way up: a block is put down to make it two steps of one
                } else if (motor.stuckCount() > 8) {
                    return failStairs("cannot reach the top " + s.top.toShortString() + " from " + feet.toShortString());
                }
            }
            case 1 -> {
                // down the steps to where the digging stopped, one step after the other
                Bases.Staircase s = stairs;
                if (s == null) {
                    return Status.FAILED;
                }
                int i = stepIndex(feet);
                if (stalled(300)) {
                    return failStairs("no further down at " + feet.toShortString() + " (step " + i + " of " + s.steps() + ")");
                }
                if (i < 0) {
                    if (feet.getY() <= s.top.getY() - 2 && feet.distManhattan(s.top) <= 6) {
                        abandonStairs("fell into a hole by the top", false); // jumping back up at the top does not work from down here
                        return Status.WORKING;
                    }
                    if (feet.distManhattan(s.top) <= 3) {
                        // right by the top step: onto it
                        motor.moveToward(Vec3.atBottomCenterOf(s.top));
                        if (s.top.getY() > feet.getY() && self.onGround()) {
                            motor.jump();
                        }
                        return stuck > 80 ? failStairs("stuck by the top at " + feet.toShortString()) : Status.WORKING;
                    }
                    if (++offSteps > 4) {
                        return failStairs("the steps are gone at " + feet.toShortString()); // (built over, dug away: up and down between the top and there for minutes)
                    }
                    toStage(0); // not on the stairs (any more): to the top first
                    return Status.WORKING;
                }
                progress(i);
                if (i >= s.steps()) {
                    toStage(2);
                    return Status.WORKING;
                }
                if (self.onGround()) {
                    motor.moveToward(Vec3.atBottomCenterOf(s.top.relative(s.dir, i + 1).below(i + 1)));
                }
                if (stuck > 8 && mendWay(feet, s, true)) {
                    return Status.WORKING; // something in the way of the next step: dug out
                }
                if (stuck > 80) {
                    return failStairs("stuck on step " + i + " of " + s.steps() + " at " + feet.toShortString());
                }
            }
            case 3 -> {
                return tunnelTick(feet);
            }
            case 4 -> {
                if (siteGoal == null || stalled(900) || Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(siteGoal)) < 3.0) {
                    siteGoal = null;
                    toStage(2);
                    motor.resetStuck();
                    return Status.WORKING;
                }
                motor.navigate(Vec3.atBottomCenterOf(siteGoal), 1.5, false);
                debug = "out to a site of our own " + siteGoal.toShortString();
                if (motor.stuckCount() > 10) {
                    siteGoal = null;
                    toStage(2);
                }
                return Status.WORKING;
            }
            default -> {
                return digTick(feet);
            }
        }
        return Status.WORKING;
    }

    /** Below the recorded end, but one or two steps down the same staircase (on any of its lanes) with the middle of that step open: nobody fell off it. */
    private boolean furtherDown(Bases.Staircase s, BlockPos feet) {
        int k = s.top.getY() - feet.getY();
        BlockPos middle = s.top.relative(s.dir, k).below(k);
        BlockPos off = feet.subtract(middle);
        return k > s.steps() && k <= s.steps() + 2 && off.getX() * s.dir.getStepX() + off.getZ() * s.dir.getStepZ() == 0 && Math.abs(off.getX()) + Math.abs(off.getZ()) <= 2
                && !solid(middle) && !solid(middle.above()) && solid(middle.below());
    }

    private Status digTick(BlockPos feet) {
        if (stairs == null) {
            Direction d = pickDirection(feet);
            if (d != null && bases().shaftNear(self.level().dimension(), feet, 4)) {
                d = null; // a shaft goes down right here: a staircase beside it would cut into it
            }
            if (d == null) {
                if (!movedOff && self.level().canSeeSky(feet.above()) && (siteGoal = freshSite()) != null) {
                    movedOff = true; // beside a house, a shaft, the water...: a little way off, not another job for five minutes
                    toStage(4);
                    motor.resetStuck();
                    return Status.WORKING;
                }
                ended("no way down");
                noWayAt = feet;
                noWayUntil = self.level().getGameTime() + 6000;
                return Status.FAILED;
            }
            stairs = bases().addStaircase(self.level().dimension(), feet, d);
            debug = "new staircase " + feet.toShortString() + " " + d;
            trace("new@" + feet.toShortString() + d);
        }
        Bases.Staircase s = stairs;
        progress(-s.end.getY());
        if (stalled(400)) {
            return failStairs("no progress digging at " + feet.toShortString());
        }
        if (self.onGround() && feet.equals(s.end.relative(s.dir).below())) {
            stepsDug++; // stepped down onto the new step: the staircase grows along its line only
            s.end = feet.immutable();
            bases().setDirty();
        } else if (!feet.equals(s.end) && !feet.equals(s.end.relative(s.dir))) { // (just past the end, level with it: on the way down onto the next step)
            if (!self.onGround()) {
                return Status.WORKING; // in the air (stepping down): see where we land
            }
            if (self.onGround() && furtherDown(s, feet)) {
                stepsDug++; // on the lane beside the new step, or a step another clone has dug already: the same staircase, further down
                s.end = s.top.relative(s.dir, s.top.getY() - feet.getY()).atY(feet.getY());
                bases().setDirty();
                return Status.WORKING;
            }
            if (feet.getY() < s.end.getY()) {
                abandonStairs("off the line below the end", true); // fell / was pushed down: the record no longer fits the stone
                return Status.WORKING;
            }
            if (feet.distManhattan(s.end) > 3) {
                toStage(0); // away from the bottom: back down the stairs
                return Status.WORKING;
            }
            if (self.onGround()) {
                motor.moveToward(Vec3.atBottomCenterOf(s.end));
            }
            return stuck > 60 ? failStairs("cannot get to the end " + s.end.toShortString() + " from " + feet.toShortString()) : Status.WORKING;
        }
        if (feet.getY() <= target()) {
            if (branchable(s)) {
                toStage(3); // deep enough, but no iron / diamonds yet: along the level
                return Status.WORKING;
            }
            s.finished = true;
            bases().setDirty();
            return Status.DONE;
        }
        // the next step: one ahead, one down from the end; head room for walking down into it
        BlockPos next = s.end.relative(s.dir).below();
        java.util.List<BlockPos> clear = bodyCells(next); // (the cells the whole body needs at that step, not a player's three)
        for (BlockPos p : clear) {
            if (solid(p)) {
                if (!diggable(p)) {
                    s.finished = true; // water, lava, bedrock...: this staircase ends here
                    bases().setDirty();
                    debug = "stopped at " + p.toShortString() + " " + self.level().getBlockState(p);
                    ended("stopped by " + whyNot(p));
                    return Status.DONE;
                }
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, self.level().getBlockState(p)));
                mineClaimed(p);
                return Status.WORKING;
            }
        }
        BlockPos floor = next.below();
        if (!solid(floor)) {
            int slot = Equipment.pillarBlockSlot(self);
            if (slot < 0 || !self.level().getFluidState(floor).isEmpty()) {
                s.finished = true;
                bases().setDirty();
                debug = "nothing to stand on at " + floor.toShortString();
                ended("nothing to stand on" + (self.level().getFluidState(floor).isEmpty() ? "" : " (liquid)"));
                return Status.DONE;
            }
            Equipment.select(self, slot);
            motor.placeBlockAt(floor);
            return Status.WORKING;
        }
        // a second lane beside the step (feet, head, and the head room of the step down): the clones go up and down past one another instead of jamming in a one-wide hole
        if (wide() && digLane(next, s.dir, lanes())) { // (more lanes the more clones are about: a crowd of ten gets four)
            return Status.WORKING;
        }
        // step down
        motor.moveToward(Vec3.atBottomCenterOf(next));
        if (stuck > 60) {
            return failStairs("cannot step down to " + next.toShortString() + " from " + feet.toShortString());
        }
        return Status.WORKING;
    }

    public static boolean isJunk(net.minecraft.world.item.Item it) {
        return JUNK.contains(it)&&!Masonry.material(it);
    }

    private static final java.util.Set<net.minecraft.world.item.Item> JUNK = java.util.Set.of(Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.TUFF,
            Items.DIRT, Items.COARSE_DIRT, Items.GRAVEL, Items.COBBLED_DEEPSLATE, Items.DEEPSLATE, Items.CALCITE, Items.SMOOTH_BASALT, Items.DRIPSTONE_BLOCK);

    /**
     * The bag fills up with stone nobody wants after a stretch of tunnel (granite, tuff, dirt, a mountain of cobblestone): with
     * few free slots left, throw the lot away (keeping cobblestone for 96) instead of walking home to a chest with it.
     */
    public void dropJunk() {
        var inv = self.getInventory();
        int free = 0;
        for (ItemStack s : inv.items) {
            if (s.isEmpty()) {
                free++;
            }
        }
        if (free > 6) {
            return;
        }
        int cobble = 0;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.isEmpty()) {
                continue;
            }
            if (JUNK.contains(s.getItem())&&!Masonry.material(s.getItem())) {
                inv.setItem(i, ItemStack.EMPTY);
            } else if (s.is(Items.COBBLESTONE)) {
                if (cobble >= 96) {
                    inv.setItem(i, ItemStack.EMPTY);
                } else {
                    cobble += s.getCount();
                }
            }
        }
        trace("junk");
    }

    /** No liquid in the cell or next to it. */
    private boolean dry(BlockPos p) {
        ServerLevel level = self.serverLevel();
        if (!level.getFluidState(p).isEmpty()) {
            return false;
        }
        for (Direction f : Direction.values()) {
            if (!level.getFluidState(p.relative(f)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** The cells (2 high) ahead in direction {@code d} from {@code tip}: nothing in the way that cannot be dug, no liquid. */
    private boolean openAhead(BlockPos tip, Direction d) {
        BlockPos next = tip.relative(d);
        for (BlockPos p : new BlockPos[]{next, next.above()}) {
            if (solid(p) ? !diggable(p) : !dry(p)) {
                return false;
            }
        }
        return true;
    }

    /** The way on is blocked (water, lava, bedrock...): turn if a side is open, else this staircase ends here. */
    private Status turnOrFinish(Bases.Staircase s, Direction d, String why) {
        BlockPos tip = s.tunnelEnd != null ? s.tunnelEnd : s.end;
        for (Direction t : new Direction[]{d.getClockWise(), d.getCounterClockWise()}) {
            if (openAhead(tip, t)) {
                s.tunnelDir = t;
                trace("turn@" + tip.toShortString() + t);
                return Status.WORKING;
            }
        }
        s.finished = true;
        bases().setDirty();
        debug = "tunnel ends at " + tip.toShortString() + ": " + why;
        ended("tunnel ends: " + why);
        return Status.DONE;
    }

    /** Level with the target depth and iron / diamonds still to find: a 1x2 tunnel straight on, turning right every so often. */
    private Status tunnelTick(BlockPos feet) {
        Bases.Staircase s = stairs;
        if (s == null) {
            toStage(2);
            return Status.WORKING;
        }
        if (!Progression.digWanted(self) || s.tunnelLen >= TUNNEL_CAP) {
            s.finished = true;
            bases().setDirty();
            return Status.DONE;
        }
        boolean hungry = self.getFoodData().getFoodLevel() < 10 && FoodAid.foodItems(self) == 0 && !Senses.hasFood(self);
        boolean noPick = pickTier() < 0; // it broke: wood for a new one is up there
        if (self.getHealth() < self.getMaxHealth() * 0.5f || hungry || noPick) {
            debug = "leaves the tunnel: " + (noPick ? "no pickaxe" : hungry ? "hungry" : "hurt");
            ascending = true; // (the tunnel stays: it is carried on later) - up the stairs first: nothing to eat down here
            toStage(0);
            return Status.WORKING;
        }
        progress(s.tunnelLen);
        if (stalled(300)) {
            return failStairs("no progress in the tunnel at " + feet.toShortString());
        }
        if (ticks % 100 == 0) {
            dropJunk();
        }
        BlockPos tip = s.tunnelEnd != null ? s.tunnelEnd : s.end;
        Direction d = s.tunnelDir != null ? s.tunnelDir : s.dir;
        if (!feet.equals(tip)) {
            if (!self.onGround()) {
                return Status.WORKING;
            }
            if (!feet.equals(tip.relative(d))) {
                if (feet.distManhattan(tip) > 2) {
                    motor.navigate(Vec3.atBottomCenterOf(tip), 1.0, false); // back to where the digging stopped
                    return motor.stuckCount() > 8 ? failStairs("cannot get to the tunnel tip " + tip.toShortString() + " from " + feet.toShortString()) : Status.WORKING;
                }
                motor.moveToward(Vec3.atBottomCenterOf(tip));
                return stuck > 60 ? failStairs("cannot get back to the tunnel tip at " + feet.toShortString()) : Status.WORKING;
            }
            // stepped forward onto the cell just dug
            s.tunnelEnd = feet.immutable();
            s.tunnelLen++;
            tunnelDug++;
            bases().setDirty();
            tip = s.tunnelEnd;
            if (s.tunnelLen % TURN_EVERY == 0) {
                s.tunnelDir = d.getClockWise();
                d = s.tunnelDir;
            }
        }
        BlockPos next = tip.relative(d);
        for (BlockPos p : new BlockPos[]{next.above(), next}) {
            if (solid(p)) {
                if (!diggable(p)) {
                    return turnOrFinish(s, d, "cannot dig " + p.toShortString() + " " + self.level().getBlockState(p));
                }
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, self.level().getBlockState(p)));
                mineClaimed(p);
                return Status.WORKING;
            }
            if (!dry(p)) {
                return turnOrFinish(s, d, "liquid at " + p.toShortString());
            }
        }
        BlockPos floor = next.below();
        if (!solid(floor)) {
            int slot = Equipment.pillarBlockSlot(self);
            if (slot < 0 || !dry(floor)) {
                return turnOrFinish(s, d, "no floor at " + floor.toShortString());
            }
            Equipment.select(self, slot);
            motor.placeBlockAt(floor);
            return Status.WORKING;
        }
        motor.moveToward(Vec3.atBottomCenterOf(next));
        return stuck > 60 ? failStairs("cannot step on in the tunnel at " + feet.toShortString()) : Status.WORKING;
    }

    /** A direction with solid ground to dig into (no liquid, no drop right ahead). */
    @Nullable
    private Direction pickDirection(BlockPos feet) {
        StringBuilder why = new StringBuilder();
        for (int i = 0; i < 4; i++) { // (each clone its own way first: with north for everybody the staircases of a crowd ran into one another)
            Direction d = Direction.from2DDataValue(self.getUUID().hashCode() + i & 3);
            BlockPos next = feet.relative(d).below();
            boolean floor = solid(next.below()) || Equipment.pillarBlockSlot(self) >= 0 && self.level().getFluidState(next.below()).isEmpty()
                    && solid(next.below(2));
            boolean a = diggable(next);
            boolean b = diggable(next.above());
            boolean c = diggable(next.above(2));
            if (floor && a && b && c) {
                return d;
            }
            why.append(' ').append(d).append(floor ? "" : ":nofloor").append(a ? "" : ":step").append(b ? "" : ":head").append(c ? "" : ":top");
        }
        debug = "no way down at " + feet.toShortString() + why;
        trace("nodir@" + feet.toShortString());
        return null;
    }

    /** Walking back up an existing staircase (no digging needed, so no pickaxe needed). */
    public boolean isAscending() {
        return ascending;
    }

    public boolean busy() {
        return stairs != null && stage >= 0;
    }
}
