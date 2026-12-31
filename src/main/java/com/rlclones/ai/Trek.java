package com.rlclones.ai;

import javax.annotation.Nullable;
import com.rlclones.Config;
import com.rlclones.clone.Bases;
import com.rlclones.clone.ClonePlayer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Cross country with a pickaxe and a stack of blocks: one plan over walking, digging, bridging, steps and pillars (the usual path finder only
 * walks). For the Nether, the way down to a stronghold and the islands of the End. A long way is planned a piece at a time.
 */
public final class Trek {
    public enum Status {WORKING, ARRIVED, FAILED}

    private static final int MAX_NODES = 2000;
    private static final int NEVER = 1 << 20;
    private static final int PLACE = 14;

    private final ClonePlayer self;
    private final Motor motor;
    private BlockPos goal;
    private double near;
    private final ArrayDeque<BlockPos> steps = new ArrayDeque<>();
    private BlockPos from;
    private boolean fallen;
    private int stepTicks;
    private int fails;
    private double best;
    /** Cells that turned out not to work, for the rest of this trek. */
    private final LongOpenHashSet avoid = new LongOpenHashSet();
    public int plans;
    public int stepsDone;
    public int blocksPlaced;
    public String debug = "";
    /** The last step that did not work out. */
    public String trouble = "";

    // one plan's view of the world
    private ServerLevel level;
    private final Long2IntOpenHashMap digCosts = new Long2IntOpenHashMap();
    private final Map<BlockState, Integer> digTicks = new IdentityHashMap<>();
    private LevelChunk lastChunk;
    private int blocks;
    /** The goal is a long way off: over the hills, being higher than it costs nothing (soak: through a mountain of 330 blocks, three pickaxes and then by hand, 30000 ticks). */
    private boolean farOff;

    public Trek(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
        digCosts.defaultReturnValue(-1);
    }

    /** How often it was carried off its way since it last got nearer. */
    private int pushed;

    public void reset() {
        pushed = 0;
        goal = null;
        steps.clear();
        avoid.clear();
        fails = 0;
    }

    /** Go on towards {@code to}; call every tick. ARRIVED within {@code near} blocks of it. */
    public Status to(BlockPos to, double near) {
        if (goal == null || goal.distSqr(to) > 256) {
            reset();
            goal = to.immutable();
            best = Double.MAX_VALUE;
        } else if (!goal.equals(to)) {
            goal = to.immutable(); // it moves: the piece of the way in hand is walked all the same
            best = Double.MAX_VALUE;
        }
        this.near = near;
        level = self.serverLevel();
        BlockPos feet = feet();
        if (self.position().distanceTo(Vec3.atBottomCenterOf(goal)) <= near && (self.onGround() || self.isInWater() || self.onClimbable())) { // (at the top of a leap one is not there yet: the block
            // that goes under it was never put down, and it leapt on the spot for thousands of ticks, a new plan every time)
            steps.clear();
            return Status.ARRIVED;
        }
        if (self.isInLava()) {
            steps.clear();
            outOfLava(feet);
            return Status.WORKING;
        }
        if (steps.isEmpty()) {
            if (!self.onGround() && !self.isInWater() && !self.onClimbable() /* (in the vines nobody ever lands) */) {
                return Status.WORKING; // land first
            }
            if (!plan(feet)) {
                debug = "no way from " + feet.toShortString() + " to " + goal.toShortString();
                return ++fails >= 3 ? Status.FAILED : Status.WORKING;
            }
            from = feet;
            stepTicks = 0;
        }
        BlockPos next = steps.peek();
        if (edge || trace) {
            if (path.length() > 900) {
                path.delete(0, 450);
            }
            path.append(String.format(java.util.Locale.ROOT, "[%.2f,%.2f,%.2f%s %s>%d,%d,%d]", self.getX(), self.getY(), self.getZ(), self.onGround() ? "" : "^", doing.length() > 6 ? doing.substring(0, 6) : doing,
                    next.getX() - feet.getX(), next.getY() - feet.getY(), next.getZ() - feet.getZ()));
        }
        if (feet.equals(next) && (self.onGround() || self.isInWater())) {
            steps.poll();
            from = next;
            stepTicks = 0;
            stepsDone++;
            double left = Math.sqrt(next.distSqr(goal));
            if (left < best - 4) {
                best = left;
                fails = 0;
                pushed = 0;
            }
            return Status.WORKING;
        }
        if (stepTicks == 0) {
            budget = 160;
            edge = overDrop(next) || overDrop(from);
        }
        if (++stepTicks > budget) {
            avoid.add(next.asLong());
            trouble = "stuck " + from.toShortString() + " -> " + next.toShortString() + " at " + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", self.getX(), self.getY(), self.getZ())
                    + " doing " + doing + " (" + motor.mineDebug() + ")" + around(feet);
            steps.clear();
            return ++fails >= 6 ? Status.FAILED : Status.WORKING;
        }
        boolean above = feet.getX() == next.getX() && feet.getZ() == next.getZ() && feet.getY() > next.getY(); // (on the edge, about to drop)
        if (!above && feet.getY() < next.getY() - 3 && !fallen) {
            fallen = true;
            com.rlclones.RLClones.LOGGER.info("TREK-FALL {} {} -> {} at {} {}", self.getGameProfile().getName(), from.toShortString(), next.toShortString(), feet.toShortString(), path);
        } else if (self.onGround()) {
            fallen = false;
        }
        if ((self.onGround() || self.isInWater()) && !feet.equals(from) && !above && feet.distManhattan(next) > 3) {
            trouble = "off the way " + from.toShortString() + " -> " + next.toShortString() + " at " + feet.toShortString() + around(feet);
            steps.clear(); // pushed off the way
            if (++pushed < 4) {
                return Status.WORKING;
            }
            pushed = 0;
            avoid.add(from.asLong());
            avoid.add(next.asLong()); // again and again: a current (soak: at the same step for 130000 ticks)
            return ++fails >= 6 ? Status.FAILED : Status.WORKING;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) { // lava on its way to us: a block into it before it is here
            for (int y = 0; y < 2; y++) {
                BlockPos p = feet.relative(d).above(y);
                if (lava(p) && !level.getFluidState(p).isSource() && blocks > 0 && plugs < 40 && seals(feet, p)) {
                    plugs++;
                    put(p);
                    return Status.WORKING;
                }
            }
        }
        plugs = 0;
        go(feet, next);
        return steps.isEmpty() && ++fails >= 6 ? Status.FAILED : Status.WORKING; // (given up, and planned anew from the same place: not for ever)
    }

    /** A block into the lava beside us keeps it out only under a ceiling; in the open it is dammed up and comes over the top, down on our heads (soak: five of eight that fell into lava had done it themselves). */
    private boolean seals(BlockPos feet, BlockPos p) {
        return level.getBlockState(feet.above(2)).blocksMotion() || level.getBlockState(p.atY(feet.getY() + 2)).blocksMotion();
    }

    /** Just come up out of the lava, and nothing but lava under us. */
    boolean overLava() {
        level = self.serverLevel();
        return self.tickCount - burntAt < 20 && !self.onGround() && lava(feet().below());
    }

    /** In the lava, whatever it was about: out of it. */
    public void leaveLava() {
        level = self.serverLevel();
        steps.clear();
        outOfLava(feet());
    }

    /** The nearest dry place to stand on, by a way a body fits through: there, before anything else is thought about (it stood in it and tried to shut out the next cell of it, until it was burnt). */
    private void outOfLava(BlockPos feet) {
        doing = "out of the lava";
        int slot = Equipment.pillarBlockSlot(self);
        if (slot >= 0 && !lava(feet) && lava(feet.below()) && self.getY() >= feet.getY() && Config.get(Config.ALLOW_BLOCK_PLACING, true)) {
            Equipment.select(self, slot); // the banks are higher than a leap out of it: a block under us (soak: up and down between them for 144 ticks in full armour, and dead)
            motor.placeBlockAt(feet.below());
        }
        var back = new java.util.HashMap<BlockPos, BlockPos>();
        var queue = new java.util.ArrayDeque<BlockPos>();
        back.put(feet, feet);
        queue.add(feet);
        BlockPos bank = null;
        Vec3 off = self.position().subtract(Vec3.atBottomCenterOf(feet));
        Direction[] nearest = LEVEL_FIRST.clone(); // (of two banks as far off the one on our side of the cell: a cell is 25 ticks in it, and two of them the end)
        java.util.Arrays.sort(nearest, 0, 4, java.util.Comparator.comparingDouble(d -> -off.x * d.getStepX() - off.z * d.getStepZ()));
        BlockPos chosen = self.tickCount - burntAt < 20 ? shore : null; // (and kept to: at the edge of a cell it went to and fro until it was dead)
        burntAt = self.tickCount;
        search:
        while (!queue.isEmpty() && back.size() < 600) {
            BlockPos at = queue.poll();
            for (Direction d : nearest) {
                BlockPos p = at.relative(d);
                if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty() || back.putIfAbsent(p, at) != null) {
                    continue;
                }
                queue.add(p);
                if (open(level.getBlockState(p), p) && open(level.getBlockState(p.above()), p.above()) && level.getBlockState(p.below()).blocksMotion()) {
                    bank = bank == null || p.equals(chosen) ? p : bank;
                    if (chosen == null || p.equals(chosen)) {
                        break search;
                    }
                }
            }
        }
        shore = bank;
        BlockPos to = from == null ? feet : from;
        for (BlockPos p = bank; p != null && !p.equals(feet); p = back.get(p)) {
            if (p.getX() != feet.getX() || p.getZ() != feet.getZ()) {
                to = p; // (the first one that is not straight above us)
            }
        }
        motor.dare();
        motor.moveToward(Vec3.atBottomCenterOf(to));
        if (to.getY() > feet.getY() || !lava(feet.above())) {
            motor.jump(); // (not on the level in a fall of lava: that is swimming up it, 130 ticks until it was dead)
        }
    }

    @Nullable
    private BlockPos shore;
    private int burntAt = -1000;

    private static final Direction[] LEVEL_FIRST = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN};

    /** Ticks spent in a row on shutting lava out. */
    private int plugs;

    private boolean lava(BlockPos p) {
        return level.getFluidState(p).is(FluidTags.LAVA);
    }

    /** Ticks this step may take (more when something hard is dug by hand). */
    private int budget = 160;
    /** (Soaks) the last ticks of every step, not only along an edge. */
    public static boolean trace;
    /** The last ticks along an edge, for the log when one falls all the same. */
    private final StringBuilder path = new StringBuilder();
    @Nullable
    public Direction heading() {
        BlockPos next = steps.peek();
        return next == null || from == null || next.getX() == from.getX() && next.getZ() == from.getZ() ? null : Direction.getNearest(next.getX() - from.getX(), 0, next.getZ() - from.getZ());
    }

    /** Where it is on the way, for the soak log. */
    public String state() {
        return steps.size() + " left, " + stepTicks + "/" + budget + " ticks on " + (steps.isEmpty() || from == null ? "-" : from.toShortString() + " -> " + steps.peek().toShortString()) + ", " + plans + " plans, " + fails + " fails, "
                + doing + " (" + motor.mineDebug() + ")" + (self.onGround() ? "" : " in the air") + String.format(java.util.Locale.ROOT, " %.2f,%.2f,%.2f", self.getX(), self.getY(), self.getZ());
    }

    public String path() {
        return doing + " " + path + around(self.blockPosition());
    }

    /** On a bridge or a ledge over a deadly drop, in the middle of a step. */
    public boolean onEdge() {
        return edge && !steps.isEmpty() && self.onGround() && overDrop(self.blockPosition());
    }

    /** The same, also in the middle of a hop. */
    public boolean beside() {
        return edge && !steps.isEmpty();
    }

    /** A deadly drop beside this step: crouched, as nobody slips off an edge that way. */
    private boolean edge;

    boolean overDrop(BlockPos cell) {
        level = self.serverLevel();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(cell.getX() + dx, cell.getY() - 1, cell.getZ() + dz);
                int deep = 0;
                while (deep < 8 && level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty()) {
                    p.move(Direction.DOWN);
                    deep++;
                }
                if (deep >= 8 || level.getFluidState(p).is(FluidTags.LAVA)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String around(BlockPos p) {
        if (level == null) {
            return ""; // (has not walked anywhere yet)
        }
        StringBuilder sb = new StringBuilder(" near:");
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 2, 1))) {
            BlockState st = level.getBlockState(q);
            if (q.getY() >= p.getY() && !st.isAir() && !st.isCollisionShapeFullBlock(level, q)) {
                sb.append(' ').append(q.getX() - p.getX()).append(q.getY() - p.getY()).append(q.getZ() - p.getZ()).append(st.getBlock().getDescriptionId().replace("block.minecraft.", ""));
            }
        }
        return sb.toString();
    }

    /** The cell the feet are in (on farmland, soul sand... that is the one above the block stood on). */
    private BlockPos feet() {
        BlockPos p = self.blockPosition();
        return self.onGround() && self.getY() - p.getY() > 0.8 ? p.above() : p;
    }

    // ------------------------------------------------------------------ doing it

    private void go(BlockPos feet, BlockPos next) {
        int dy = next.getY() - from.getY();
        boolean straight = next.getX() == from.getX() && next.getZ() == from.getZ();
        BlockPos side = next.atY(from.getY());
        if (straight && dy > 0) {
            if (clear(from.above(2))) {
                pillar(next);
            }
            return;
        }
        if (straight) {
            if (clear(next) && self.onGround()) { // falls into the hole; off the middle of it the block beside it holds one up (soak: 200 ticks at the rim, at night)
                doing = "into the hole";
                motor.dare();
                motor.movePrecisely(new Vec3(next.getX() + 0.5, self.getY(), next.getZ() + 0.5));
            }
            return;
        }
        boolean ready = dy > 0 ? clear(from.above(2)) && clear(next.above()) && clear(next) : clear(side.above()) && clear(side);
        for (int y = 1; ready && y <= -dy; y++) {
            ready = clear(side.below(y));
        }
        if (!ready) {
            return;
        }
        BlockPos floor = next.below();
        if (!holds(floor) && !water(next)) {
            if (dy > 0 && !holds(floor.below()) && !holds(floor.relative(Direction.getNearest(next.getX() - from.getX(), 0, next.getZ() - from.getZ())))) {
                floor = floor.below(); // a step up in the open: the block under it first
            }
            put(floor);
            return;
        }
        doing = "walks";
        if (self.isInWater() && self.getY() < next.getY() + 0.4) {
            motor.jump(); // keeps afloat
        }
        Vec3 to = Vec3.atBottomCenterOf(next);
        motor.lookAt(to.add(0, 1.2, 0));
        if (edge && dy >= 0 && self.onGround()) {
            motor.sneak(true);
        } else {
            motor.dare(); // (the plan has seen to the floor)
        }
        if (edge && dy < 0 && holds(from.below()) /* (on the rim of a hole that is slow enough to go down it instead) */) {
            Vec3 way = new Vec3(to.x - self.getX(), 0, to.z - self.getZ());
            motor.movePrecisely(self.position().add(way.length() < 0.15 ? way : way.normalize().scale(0.15))); // let down slowly: the swing of a stride goes past a single block
        } else {
            motor.moveToward(to);
        }
        if (next.getY() > self.getY() + 0.6 && Motor.horizontalDistance(self.position(), to) < 1.3) {
            motor.jump();
        }
    }

    /** True once nothing is in the way in this cell. */
    private boolean clear(BlockPos p) {
        if (open(level.getBlockState(p), p)) {
            return true;
        }
        if (lava(p)) { // it has run in since the plan was made: shut out, and another way round
            avoid.add(p.asLong());
            if (seals(self.blockPosition(), p)) {
                put(p);
            }
            steps.clear();
            return false;
        }
        for (Direction d : Direction.values()) {
            if (d != Direction.DOWN && lava(p.relative(d))) { // it has run up behind it since the plan was made
                avoid.add(p.asLong());
                steps.clear();
                return false;
            }
        }
        if (p.equals(feet().below()) && !holds(p.below()) && !water(p.below()) && !holds(p.below(2)) && !holds(p.below(3))) {
            avoid.add(p.asLong());
            steps.clear(); // the next one of us down the shaft has dug on: another way (soak: three at the bottom of it, from full health)
            return false;
        }
        BlockPos under = self.blockPosition().below();
        if (self.isInWater() && !self.onGround() && blocks > 0) { // afloat it takes five times as long, more than there is air (or patience) for: something to stand on
            boolean bare = water(under);
            for (Direction d : Direction.values()) {
                if (water(under) && holds(under.relative(d))) {
                    put(under);
                    return false;
                }
            }
            if (!bare) { // (in the middle of deep water there is nothing to put a block on: dug afloat then; soak, one held a block out for thousands of ticks)
                motor.dive();
            }
        }
        doing = "digs " + p.toShortString() + " " + level.getBlockState(p).getBlock().getDescriptionId();
        motor.stop();
        budget = Math.max(budget, 160 + 2 * Math.min(1000, digTicks.getOrDefault(level.getBlockState(p), 0)));
        Equipment.select(self, Equipment.bestToolSlot(self, level.getBlockState(p)));
        motor.mine(p);
        if (motor.mineDebug().startsWith("stair tread")) { // somebody's staircase: round it, there is no digging through (soak: 2400 ticks before one of its steps)
            avoid.add(p.asLong());
            steps.clear();
        }
        return false;
    }

    private String doing = "";

    private void put(BlockPos p) {
        doing = "puts a block at " + p.toShortString() + " " + level.getBlockState(p).getBlock().getDescriptionId();
        motor.stop();
        int slot = Equipment.pillarBlockSlot(self);
        if (slot < 0) {
            steps.clear();
            return;
        }
        Equipment.select(self, slot);
        motor.sneak(true);
        if (self.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p))) {
            BlockPos feet = feet();
            motor.moveToward(Vec3.atBottomCenterOf(feet.equals(p) ? from : feet)); // we stand in its way ourselves (or lean over into it): a step back
            return;
        }
        if (motor.placeBlockAt(p)) {
            blocksPlaced++;
        }
    }

    private void pillar(BlockPos next) {
        int slot = Equipment.pillarBlockSlot(self);
        if (slot < 0) {
            steps.clear();
            return;
        }
        Equipment.select(self, slot);
        Vec3 middle = Vec3.atBottomCenterOf(from);
        motor.movePrecisely(middle);
        if (Motor.horizontalDistance(self.position(), middle) > 0.2) {
            return;
        }
        if (self.getY() >= next.getY()) {
            if (motor.placeBlockAt(from)) {
                blocksPlaced++;
            }
        } else if (self.onGround()) {
            self.jumpFromGround();
        }
    }

    // ------------------------------------------------------------------ planning

    /** Under water at the start of the way. */
    private boolean dived;

    private record Node(long pos, int cost, int estimate) {
    }

    private boolean plan(BlockPos start) {
        plans++;
        farOff = level.dimension() == Level.OVERWORLD && Math.abs(start.getX() - goal.getX()) + Math.abs(start.getZ() - goal.getZ()) > 100;
        digCosts.clear();
        digTicks.clear();
        lastChunk = null;
        blocks = 0;
        for (ItemStack s : self.getInventory().items) {
            if (Equipment.isBuildingBlock(self, s)) {
                blocks += s.getCount();
            }
        }
        if (!Config.get(Config.ALLOW_BLOCK_PLACING, true)) {
            blocks = 0;
        }
        dived = water(start) && water(start.above());
        var cost = new Long2IntOpenHashMap();
        cost.defaultReturnValue(Integer.MAX_VALUE);
        var parent = new Long2LongOpenHashMap();
        var closed = new LongOpenHashSet();
        var queue = new PriorityQueue<Node>((a, b) -> Integer.compare(a.estimate, b.estimate));
        long first = start.asLong();
        cost.put(first, 0);
        int h0 = guess(start);
        queue.add(new Node(first, 0, h0));
        long found = first;
        int foundH = h0;
        while (!queue.isEmpty() && closed.size() < (fails == 0 ? MAX_NODES : 4 * MAX_NODES)) {
            Node n = queue.poll();
            if (!closed.add(n.pos)) {
                continue;
            }
            BlockPos p = BlockPos.of(n.pos);
            int h = guess(p);
            if (h < foundH) {
                foundH = h;
                found = n.pos;
            }
            if (Math.sqrt(p.distSqr(goal)) <= Math.max(0.5, near - 0.5)) {
                found = n.pos;
                break;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos side = p.relative(d);
                int in = 4 + dig(side.above()) + dig(side);
                if (in < NEVER) {
                    relax(n, side, in + floor(side.below(), true), cost, parent, queue);
                    // down one, two or three
                    for (int k = 1; k <= 3; k++) {
                        BlockPos down = side.below(k);
                        int c = dig(down);
                        if (c >= NEVER || k > 1 && c > 0) {
                            break;
                        }
                        in += 2 + c;
                        if (holds(down.below()) || water(down)) {
                            relax(n, down, in + danger(down), cost, parent, queue);
                            break;
                        }
                    }
                }
                BlockPos up = side.above();
                int c = 7 + dig(p.above(2)) + dig(up.above()) + dig(up);
                if (c < NEVER) {
                    int f = floor(side, true);
                    if (f >= PLACE && f < NEVER && !holds(side.below())) {
                        f += PLACE;
                    }
                    relax(n, up, c + f, cost, parent, queue);
                }
            }
            if (blocks > 0) {
                relax(n, p.above(), 24 + dig(p.above(2)), cost, parent, queue);
            }
            if (holds(p.below(2))) {
                relax(n, p.below(), 6 + dig(p.below()), cost, parent, queue);
            }
        }
        if (found == first || foundH > h0 - 8 && Math.sqrt(BlockPos.of(found).distSqr(goal)) > near) {
            return false;
        }
        for (long at = found; at != first; at = parent.get(at)) {
            steps.addFirst(BlockPos.of(at));
        }
        while (steps.size() > 40) {
            steps.pollLast(); // (the end of a piece is a guess: planned again from nearer)
        }
        debug = steps.size() + " steps to " + steps.peekLast().toShortString() + " (" + closed.size() + " cells)";
        return true;
    }

    private void relax(Node n, BlockPos to, int step, Long2IntOpenHashMap cost, Long2LongOpenHashMap parent, PriorityQueue<Node> queue) {
        if (step >= NEVER || avoid.contains(to.asLong()) || level.dimension() == Level.NETHER && to.getY() > 118
                || !dived && water(to) && water(to.above())) { // (over the water, not through it)
            return;
        }
        int c = n.cost + step + (water(to) ? 8 : 0) + (level.dimension() == Level.NETHER ? exposed(to) : 0);
        if (c < cost.get(to.asLong())) {
            cost.put(to.asLong(), c);
            parent.put(to.asLong(), n.pos);
            queue.add(new Node(to.asLong(), c, c + guess(to)));
        }
    }

    /** In the Nether the way through the rock is the safe one: nobody sees us there, nobody pushes us into the lava. Five for each open side, twenty more over a lava lake. */
    private int exposed(BlockPos p) {
        int c = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            BlockState st = state(q);
            if (st == null || !st.blocksMotion()) {
                c += 5;
            }
        }
        if (c > 5) {
            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos(p.getX(), p.getY() - 2, p.getZ());
            for (int k = 0; k < 16; k += 2, q.move(Direction.DOWN, 2)) {
                BlockState st = state(q);
                if (st == null || st.blocksMotion()) {
                    break;
                }
                if (!st.getFluidState().isEmpty()) {
                    return c + 20;
                }
            }
        }
        return c;
    }

    private int guess(BlockPos p) {
        int up = p.getY() - goal.getY();
        return 6 * (Math.abs(p.getX() - goal.getX()) + Math.abs(p.getZ() - goal.getZ())) + 6 * (up > 0 && farOff ? 0 : Math.abs(up));
    }

    /** Ticks to make this cell free to walk through (0 = it is), NEVER when it cannot or must not be. */
    private int dig(BlockPos p) {
        int c = digCosts.get(p.asLong());
        if (c < 0) {
            c = digCost(p);
            digCosts.put(p.asLong(), c);
        }
        return c;
    }

    private int digCost(BlockPos p) {
        if (level.isOutsideBuildHeight(p)) {
            return NEVER;
        }
        BlockState st = state(p);
        if (st == null) {
            return NEVER;
        }
        if (open(st, p)) {
            return 0;
        }
        if (avoid.contains(p.asLong())) {
            return NEVER; // (tried: a stair tread at the height of the head, not the cell one goes to, was planned through again every tick for 42000 ticks)
        }
        if (!st.getFluidState().isEmpty() || st.getBlock() instanceof BaseFireBlock || st.is(Blocks.NETHER_PORTAL) || st.is(Blocks.END_PORTAL)
                || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || st.hasBlockEntity() || st.is(BlockTags.BEDS) || st.is(BlockTags.DOORS)
                || st.is(net.minecraftforge.common.Tags.Blocks.ORES) && !Equipment.canHarvest(self, st)) {
            return NEVER;
        }
        float hard = st.getDestroySpeed(level, p);
        if (hard < 0 || hard >= 40) {
            return NEVER;
        }
        for (Direction d : Direction.values()) {
            BlockState by = state(p.relative(d));
            if (by == null || !by.getFluidState().isEmpty() && d != Direction.DOWN && !(dived && by.getFluidState().is(FluidTags.WATER))) {
                return NEVER; // lava or water behind it (under water already there is no other way out than through the wet rock)
            }
        }
        if (fails < 2 /* (but where there is no other way: shut in by a hut they stood for good) */ && Bases.get(self.getServer()).nearest(level.dimension(), Vec3.atCenterOf(p), 8) != null) {
            return NEVER;
        }
        int ticks = digTicks.computeIfAbsent(st, s -> {
            int slot = Equipment.bestToolSlot(self, s);
            float speed = slot < 0 ? 1f : self.getInventory().items.get(slot).getDestroySpeed(s);
            return 2 + (int) Math.ceil(hard * (Equipment.canHarvest(self, s) ? 30 : 100) / Math.max(1f, speed));
        });
        BlockState above = state(p.above());
        return ticks + 4 /* (a pickaxe wears) */ + (above != null && above.getBlock() instanceof FallingBlock ? 30 : 0);
    }

    /** What standing over this cell costs: nothing on sound ground, a block to put down over air, water or lava. */
    private int floor(BlockPos p, boolean mayPlace) {
        if (holds(p)) {
            return danger(p.above());
        }
        BlockState st = state(p);
        if (st == null) {
            return NEVER;
        }
        if (water(p.above())) {
            return 0; // swimming
        }
        return mayPlace && blocks > 0 && st.canBeReplaced() && !insideFrames(p) ? PLACE + (farOff ? 12 : 0) /* (they have to last: through the water, not over it) */ + (st.getFluidState().is(FluidTags.LAVA) ? 6 : 0) + danger(p.above()) : NEVER;
    }

    /** Between the frames of an End portal: a block there would keep it shut. */
    private boolean insideFrames(BlockPos p) {
        if (level.dimension() != Level.OVERWORLD || p.getY() > 60) {
            return false;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int k = 1; k <= 3; k++) {
                BlockState st = state(p.relative(d, k));
                if (st != null && st.is(Blocks.END_PORTAL_FRAME)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Lava beside the feet (running lava: beside the head or over it too), magma or a campfire under them. */
    private int danger(BlockPos p) {
        int n = running(p.above(2)) ? RUNNING : 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState st = state(p.relative(d));
            if (running(p.relative(d)) || running(p.relative(d).above())) {
                n += RUNNING;
            } else if (st != null && (st.getFluidState().is(FluidTags.LAVA) || st.getBlock() instanceof BaseFireBlock)) {
                n += 12;
            }
        }
        BlockState under = state(p.below());
        if (under != null && (under.is(Blocks.MAGMA_BLOCK) || under.is(BlockTags.CAMPFIRES))) {
            n += 40;
        }
        return n;
    }

    /** Beside running lava a body that is not quite in the middle of its cell touches it: ten blocks round are better. */
    private static final int RUNNING = 60;

    private boolean running(BlockPos p) {
        BlockState st = state(p);
        return st != null && st.getFluidState().is(FluidTags.LAVA) && !st.getFluidState().isSource();
    }

    private boolean holds(BlockPos p) {
        BlockState st = state(p);
        return st != null && (st.isFaceSturdy(level, p, Direction.UP) || st.is(Blocks.END_PORTAL_FRAME) || st.is(Blocks.DIRT_PATH) || st.is(Blocks.FARMLAND));
    }

    private boolean water(BlockPos p) {
        BlockState st = state(p);
        return st != null && st.getFluidState().is(FluidTags.WATER) && st.getCollisionShape(level, p).isEmpty();
    }

    /** Free to walk through as it is. */
    private boolean open(BlockState st, BlockPos p) {
        return st.getCollisionShape(level, p).isEmpty() && !st.getFluidState().is(FluidTags.LAVA) && !(st.getBlock() instanceof BaseFireBlock)
                && !st.is(Blocks.COBWEB) && !st.is(Blocks.SWEET_BERRY_BUSH) && !(st.is(Blocks.NETHER_PORTAL) && !(goal != null && p.distManhattan(goal) < 3)) /* (into it only on purpose) */ && !st.is(Blocks.END_PORTAL) && !st.is(Blocks.POWDER_SNOW);
    }

    /** Null where the land is not there yet (never waited for). */
    private BlockState state(BlockPos p) {
        int x = p.getX() >> 4;
        int z = p.getZ() >> 4;
        if (lastChunk == null || lastChunk.getPos().x != x || lastChunk.getPos().z != z || lastChunk.getLevel() != level) {
            lastChunk = level.getChunkSource().getChunkNow(x, z);
            if (lastChunk == null) {
                return null;
            }
        }
        return lastChunk.getBlockState(p);
    }
}
