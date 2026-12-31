package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.entity.PathProxyEntity;
import com.rlclones.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import javax.annotation.Nullable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Turns intentions into exactly the inputs a human player has: yaw/pitch, WASD (zza/xxa), jump, sprint, sneak,
 * left click (attack / mine) and right click (use item / place). Turning speed is limited like a real mouse.
 */
public final class Motor {
    public static final double BLOCK_REACH = 4.5;
    private static final float MAX_YAW_STEP = 35f;
    private static final float MAX_PITCH_STEP = 25f;

    private final ServerPlayer self;

    // intentions for the current tick
    private Vec3 lookTarget;
    private float wantYaw;
    private float wantPitch;
    private boolean hasAngles;
    private Vec3 moveDir;
    private float forward;
    private float strafe;
    private boolean jump;
    private boolean sprint;
    private boolean sneak;
    /** Wants to go down in water (towards a goal or prey below) instead of floating up. */
    private boolean dive;
    private boolean diveHard;
    /** R-17: cut the grass in front while walking (set each tick by whoever is after seeds). */
    private boolean sweep;
    public int sweepCuts;
    /** Times the clone crouched on its own at a dangerous edge. */
    public int edgeSneaks;
    public int hazardBrakes;
    /** Crouched at a deadly edge recently. */
    private boolean atEdge;
    private int atEdgeTicks;
    public int dives;
    /** Ticks spent swimming properly (sprint-swimming under the surface) / in the swimming pose (diagnostics, tests). */
    public int swimStrokes;
    public int swimPoseTicks;
    /** Times a stroke made no headway and the clone went back to plain swimming for a while (diagnostics). */
    public int swimStalls;
    private int strokeTicks;
    @Nullable
    private Vec3 strokeFrom;
    private long strokeOffUntil = Long.MIN_VALUE;
    /** Where the path leads next / the destination, while in water (this tick's navigate call). */
    @Nullable
    private Vec3 swimSteer;
    @Nullable
    private Vec3 swimGoal;
    /** R-24: stuck in a water corner: the way we were heading, the escape stage (left, right, up, back), ticks left in it. */
    @Nullable
    private Vec3 escapeBase;
    private int escapeStage;
    private int escapeTicks;
    private int escapeAction, escapeTried;
    private int recoveryState;
    private Vec3 recoveryStart, recoveryGoal;
    private float recoveryHealth;
    private int recoveryAir;
    private long recoveryStarted;
    private com.rlclones.ai.brain.Brain recoveryBrain;
    private final java.util.Random recoveryRandom = new java.util.Random();
    private com.rlclones.ai.brain.Brain recoveryBrain() {
        return self instanceof com.rlclones.clone.ClonePlayer clone ? clone.getCloneBrain() : null;
    }
    public String recoveryReport() {
        if (recoveryBrain() == null) return "water recovery: no clone brain";
        return recoveryBrain().recovery.report() + " active=" + (recoveryStart != null);
    }
    @Nullable
    private Vec3 wetAnchor;
    private int wetTicks;
    /** Times a stall in water was broken by trying another way (diagnostics, tests). */
    public int waterEscapes;

    // path following
    private PathProxyEntity proxy;
    private Path path;
    private Vec3 pathGoal;
    private int repathTimer;
    private final com.rlclones.ai.util.UnreachableMemory failedRoutes = new com.rlclones.ai.util.UnreachableMemory();
    public int pathsSkipped;
    private int failedAccuracy=-1;
    private final com.rlclones.ai.util.UnreachableMemory failedProbes = new com.rlclones.ai.util.UnreachableMemory();
    private int failedPaths;
    @Nullable
    private BlockPos failedFrom;
    /** Where we stood when the way found led nowhere; the next search waits until we or the goal have moved, a block was dug or laid by us, or two seconds. */
    private BlockPos vainFrom;
    private static final int VAIN_WAIT = 40;

    /** Our own hands changed the world: a way may be there now. */
    private void wayMayHaveOpened() {
        if (vainFrom != null) {
            vainFrom = null;
            repathTimer = 0;
        }
    }
    private Vec3 progressAnchor;
    private double footing;
    private Vec3 roundAnchor;
    private int rounds;
    private int progressTimer;
    private int stuckCount;

    // elytra flight
    private Vec3 flightGoal;
    private int takeoffTicks;
    private int rocketCooldown;

    // mining
    private BlockPos breakingPos;
    private ServerLevel breakingLevel;
    private long lastMineCall=Long.MIN_VALUE;
    private float breakProgress;
    private BlockState breakingState;
    private long lastProgressAt = Long.MIN_VALUE;

    /** An actual, still viable block break, not merely an attempted swing or navigation target. */
    public boolean miningCommitted() {
        long now = self.level().getGameTime();
        return breakingPos != null && breakingLevel == self.level() && breakProgress > 0
                && now >= lastMineCall && now - lastMineCall <= 1
                && now >= lastProgressAt && now - lastProgressAt <= 20
                && self.isAlive() && !self.isRemoved()
                && Config.get(Config.ALLOW_BLOCK_BREAKING, true)
                && breakingLevel.hasChunkAt(breakingPos)
                && breakingLevel.getBlockState(breakingPos) == breakingState
                && !BlockClaims.takenByOther(breakingLevel, breakingPos, self.getUUID(), now);
    }

    public boolean miningCommitted(BlockPos pos) { return pos != null && pos.equals(breakingPos) && miningCommitted(); }

    public boolean committedWorkObstruction(BlockPos goal) {
        return goal != null && goal.equals(accessGoal) && miningCommitted(accessBlock);
    }
    private int breakStage = -1;

    private final Boating boating;

    public Motor(ServerPlayer self) {
        this.self = self;
        this.boating = new Boating(self, this);
    }

    public Boating boating() {
        return boating;
    }

    /** No hopping at walls this tick (fleeing into a dead end: jumping at it again helps nothing). */
    private boolean noHop;

    public void cancelJump(){jump=false;self.setJumping(false);noHop=true;}

    public void holdJumps() {
        noHop = true;
    }

    /** This tick we go over the edge on purpose (a parkour jump): no careful crouching. */
    private boolean daring;

    public void dare() {
        daring = true;
    }

    public void dive() {
        dive = true;
    }

    public void sweep() {
        sweep = true;
    }

    /** One tick of R-17: a blade of grass just ahead (within 2.5 blocks, +-45 degrees of where we walk) is cut on the way; the walk goes on. */
    private void sweepAhead() {
        if (!sweep || moveDir == null || self.isInWater() || self.isPassenger() || !com.rlclones.Config.get(com.rlclones.Config.ALLOW_BLOCK_BREAKING, true)) {
            return;
        }
        ServerLevel level = self.serverLevel();
        double len = Math.sqrt(moveDir.x * moveDir.x + moveDir.z * moveDir.z);
        if (len < 1e-4) {
            return;
        }
        BlockPos feet = self.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-3, 0, -3), feet.offset(3, 1, 3))) {
            BlockState st = level.getBlockState(p);
            if (!Farming.isGrass(st) || !self.mayInteract(level, p)) {
                continue;
            }
            double dx = p.getX() + 0.5 - self.getX();
            double dz = p.getZ() + 0.5 - self.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist <= 2.5 && (dist < 0.4 || (dx * moveDir.x + dz * moveDir.z) / (dist * len) >= 0.7071)) {
                self.gameMode.destroyBlock(p.immutable());
                if (!Farming.isGrass(level.getBlockState(p))) {
                    sweepCuts++;
                    if (self instanceof com.rlclones.clone.ClonePlayer clone && clone.controller() != null) {
                        clone.controller().farming().onSweptGrass();
                    }
                }
                return; // one attempt a tick
            }
        }
    }

    /** Stay down even when air is low (the door breath: the air is at the bottom). */
    public void diveHard() {
        dive = true;
        diveHard = true;
    }

    @javax.annotation.Nullable
    private Vec3 flyGoal;
    /** Ticks spent flying in creative (tests). */
    public int creativeFlightTicks;

    /** Creative flight straight through the air to {@code goal} (up and down as with the jump / sneak keys). */
    public void fly(Vec3 goal) {
        var ab = self.getAbilities();
        if (!ab.mayfly) {
            moveToward(goal);
            return;
        }
        if (!ab.flying) {
            ab.flying = true;
            self.onUpdateAbilities();
        }
        flyGoal = goal;
        if (horizontalDistance(self.position(), goal) > 0.25) {
            moveToward(goal);
        }
    }

    /** Stop flying (drop to the ground). */
    public void land() {
        var ab = self.getAbilities();
        if (ab.flying) {
            ab.flying = false;
            self.onUpdateAbilities();
        }
    }

    /** How far one would fall stepping off at (x, z) from the current feet level; 64 = no ground / deadly below. */
    public int dropAt(double x, double z) {
        ServerLevel level = self.serverLevel();
        BlockPos feet = BlockPos.containing(x, self.getY() + 0.01, z);
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) {
            return 0; // a wall / step, not a drop
        }
        return dropBelow(feet);
    }

    /** How far one falls who is in the cell {@code feet}. */
    public int dropBelow(BlockPos feet) {
        ServerLevel level = self.serverLevel();
        for (int d = 1; d <= 24; d++) {
            BlockPos p = feet.below(d);
            BlockState st = level.getBlockState(p);
            if (!level.getFluidState(p).isEmpty()) {
                return level.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA) ? 64 : 0; // water breaks the fall
            }
            if (!st.getCollisionShape(level, p).isEmpty()) {
                boolean hurts = st.getBlock() instanceof net.minecraft.world.level.block.MagmaBlock
                        || st.getBlock() instanceof net.minecraft.world.level.block.CactusBlock || st.is(BlockTags.FIRE) || st.is(BlockTags.CAMPFIRES);
                return hurts && d >= 2 ? 64 : d - 1;
            }
        }
        return 64;
    }

    /** Lava (flowing over the floor too) or fire in the cell we are about to walk into, or the one above it. */
    /** Lava or fire in the cells at the feet / head round {@code p} (one block each way): where a corner of the body can touch it. */
    private boolean lavaNear(BlockPos p) {
        if (com.rlclones.clone.BodyTraits.of(self).fire()) {
            return false; // a blaze's body does not mind
        }
        ServerLevel level = self.serverLevel();
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 1, 1))) {
            if (level.getFluidState(q).is(net.minecraft.tags.FluidTags.LAVA) || level.getBlockState(q).is(BlockTags.FIRE)) {
                return true;
            }
        }
        return false;
    }

    private boolean hazardAhead(float yaw, float zza, float xxa) {
        if (com.rlclones.clone.BodyTraits.of(self).fire()) {
            return false;
        }
        double rad = Math.toRadians(yaw);
        double mx = -Math.sin(rad) * zza + Math.cos(rad) * xxa;
        double mz = Math.cos(rad) * zza + Math.sin(rad) * xxa;
        double len = Math.sqrt(mx * mx + mz * mz);
        if (len < 1e-4) {
            return false;
        }
        mx /= len;
        mz /= len;
        ServerLevel level = self.serverLevel();
        for (double ahead : new double[]{0.6, 1.1}) {
            BlockPos feet = BlockPos.containing(self.getX() + mx * ahead, self.getY() + 0.01, self.getZ() + mz * ahead);
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos p = feet.above(dy);
                if (level.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA) || !self.isOnFire() /* (out of the flames by any way, but not into the lava) */ && level.getBlockState(p).is(BlockTags.FIRE)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A deadly drop ahead and firm ground still just behind (with none, on is as good as back). */
    private boolean drifting(float yaw, float zza, float xxa) {
        double rad = Math.toRadians(yaw);
        double mx = Math.cos(rad) * xxa - Math.sin(rad) * zza;
        double mz = Math.cos(rad) * zza + Math.sin(rad) * xxa;
        double len = Math.sqrt(mx * mx + mz * mz);
        return deadlyDropAhead(yaw, zza, xxa, 0.9) && dropAt(self.getX() - mx / len * 0.5, self.getZ() - mz / len * 0.5) < 4;
    }

    private boolean deadlyDropAhead(float yaw, float zza, float xxa, double slide) {
        if (com.rlclones.clone.BodyTraits.of(self).fallImmune()) {
            return false;
        }
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);
        double mx = fx * zza + lx * xxa;
        double mz = fz * zza + lz * xxa;
        double len = Math.sqrt(mx * mx + mz * mz);
        if (len < 1e-4) {
            return false;
        }
        mx /= len;
        mz /= len;
        for (double ahead : new double[]{0.5, 0.9}) {
            if (dropAt(self.getX() + mx * ahead, self.getZ() + mz * ahead) >= 4 + (self.getHealth() > 10 ? 1 : 0)) {
                return true;
            }
        }
        // brushing along a wall: the way the wall lets us slide counts too, slide blocks of it
        Vec3 v = self.getDeltaMovement();
        if (self.horizontalCollision && (v.x == 0) != (v.z == 0)) {
            double sx = v.x == 0 ? 0 : mx;
            double sz = v.z == 0 ? 0 : mz;
            for (double ahead = 0.5; ahead <= slide; ahead += 0.4) {
                if (dropAt(self.getX() + sx * ahead, self.getZ() + sz * ahead) >= 4 + (self.getHealth() > 10 ? 1 : 0)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Where to walk to work on a block: on top of it when one can stand there, else next to it. */
    public Vec3 approachPoint(BlockPos target) {
        BlockPos above = target.above();
        return self.level().getBlockState(above).getCollisionShape(self.level(), above).isEmpty()
                ? Vec3.atBottomCenterOf(above) : Vec3.atCenterOf(target);
    }

    // ------------------------------------------------------------------ intentions

    public void lookAt(Vec3 point) {
        lookTarget = point;
        hasAngles = false;
    }

    public void lookAt(Entity e) {
        AABB bb = e.getBoundingBox();
        double y = Mth.clamp(self.getEyeY(), bb.minY + bb.getYsize() * 0.2, bb.maxY - bb.getYsize() * 0.1);
        lookAt(new Vec3(e.getX(), y, e.getZ()));
    }

    public void lookAngles(float yaw, float pitch) {
        wantYaw = yaw;
        wantPitch = pitch;
        hasAngles = true;
        lookTarget = null;
    }

    public boolean hasLookIntent() {
        return lookTarget != null || hasAngles;
    }

    /** Walk in a world direction (horizontal), independent of where we look. */
    public void moveDirection(Vec3 dir) {
        Vec3 h = new Vec3(dir.x, 0, dir.z);
        moveDir = h.lengthSqr() < 1e-6 ? null : h.normalize();
    }

    public void moveToward(Vec3 point) {
        moveDirection(point.subtract(self.position()));
    }

    /** Converge on the middle of a narrow ladder column without sneak's edge-clamping or overshooting. */
    public void movePrecisely(Vec3 point) {
        Vec3 delta = new Vec3(point.x - self.getX(), 0, point.z - self.getZ());
        double distance = delta.length();
        moveDir = distance < 1e-6 ? null : delta.scale(Math.min(1.0, distance * 2.0) / distance);
        noHop = true;
    }

    public void moveAwayFrom(Vec3 point) {
        moveDirection(self.position().subtract(point));
    }

    public void forward(float f) {
        forward = f;
    }

    public void strafe(float left) {
        strafe = left;
    }

    public void jump() {
        jump = true;
    }

    public void sprint(boolean s) {
        sprint = s;
    }

    public void sneak(boolean s) {
        sneak = s;
    }

    public void stop() {
        moveDir = null;
        forward = 0;
        strafe = 0;
        sprint = false;
    }

    // ------------------------------------------------------------------ going on without a new thought

    /** The way of the hop we are in, up a step: held till we land. */
    private Vec3 hopDir;
    private long hopAt;
    private Vec3 walkGoal;
    private double walkArrive;
    private boolean walkRun;
    private long walkAt = Long.MIN_VALUE;
    private float mineStep;
    private Vec3 keptLook;
    private boolean keptAngles;
    private boolean walks;
    private boolean digs;
    private boolean steady;

    /** What was wanted this tick: is it a thing that can simply go on (walking to a goal, breaking a block, standing), or a move made for this tick only? */
    private void keepIntent() {
        long now = self.level().getGameTime();
        walks = walkAt == now;
        digs = lastMineCall == now;
        keptLook = lookTarget;
        keptAngles = hasAngles;
        steady = !(walks && digs) && !daring && !noHop && !dive && !jump && !sneak && !stairWork && flyGoal == null && forward == 0 && strafe == 0
                && (walks ? sprint == walkRun : moveDir == null);
    }

    /** Can the body go on by itself for a tick? The blow that breaks the block, and a way that needs a hop or care, are for the mind. */
    public boolean steady(boolean mayStand) {
        return steady && (walks || digs || mayStand) && (!digs || breakingPos != null && breakProgress + mineStep < 1.0F)
                && (!walks || path != null && !path.isDone() && stuckCount == 0 && !lavaNear(self.blockPosition()));
    }

    public boolean walks() {
        return walks;
    }

    /** One tick of the same again: the same walk, the same block, the same look. */
    public void goOn() {
        if (walks) {
            navigate(walkGoal, walkArrive, walkRun);
        } else if (digs) {
            mine(breakingPos);
        }
        if (keptLook != null) {
            lookTarget = keptLook;
            hasAngles = false;
        } else if (keptAngles) {
            hasAngles = true;
        }
        tick();
    }

    // ------------------------------------------------------------------ navigation

    /**
     * Walks to the goal using the vanilla path finder (with a player-sized proxy) and steers along the path.
     *
     * @return true once within {@code arrive} blocks of the goal
     */
    private Vec3 lastGoal;
    private long lastGoalTick;

    /** Where we were last trying to walk to (within the last 5 s), or null. */
    public Vec3 recentGoal() {
        return lastGoal != null && self.level().getGameTime() - lastGoalTick < 100 ? lastGoal : null;
    }

    /** Blocks the clones laid across a passage to stop an enemy (plugCorridor): a clone shut in behind one digs it out when it is the way. */
    public static final java.util.Map<BlockPos, Long> PLUGS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Stuck against a block a clone laid across the way to {@code goal}: dig it out (the cells straight ahead, feet and head). True while at it.
     * (Only the clones' own plugs: a wall or a door of a house is not for this.)
     */
    public boolean breakPlug(Vec3 goal) {
        if (!Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
            return false;
        }
        Vec3 d = goal.subtract(self.position());
        net.minecraft.core.Direction dir = net.minecraft.core.Direction.getNearest(d.x, 0, d.z);
        BlockPos lower = self.blockPosition().relative(dir);
        for (BlockPos c : new BlockPos[]{lower, lower.above()}) {
            long now=self.level().getGameTime();
            boolean bridgeWall=BridgeRetreat.removable(self.serverLevel(),c,now);
            if (bridgeWall && self instanceof com.rlclones.clone.ClonePlayer clone
                    && !Senses.threats(clone.controller().perception(),clone,now,12).isEmpty()) continue;
            if ((PLUGS.containsKey(c)||bridgeWall) && !leftAlone(c, now)) {
                if (self.level().getBlockState(c).getCollisionShape(self.level(), c).isEmpty()) {
                    PLUGS.remove(c);
                    BridgeRetreat.forget(self.serverLevel(),c);
                    continue;
                }
                Equipment.select(self, Equipment.bestToolSlot(self, self.level().getBlockState(c)));
                stop();
                if (mine(c)) {
                    PLUGS.remove(c);
                    BridgeRetreat.forget(self.serverLevel(),c);
                    resetStuck();
                }
                return true;
            }
        }
        return false;
    }

    /**
     * A big body (taller / wider than a player) pressed against leaves, branches, a ledge: the path was made for a player. The blocks its box
     * touches a little way ahead (not the floor) are dug out, one at a time. True while at it.
     */
    private boolean breakBodyWay(Vec3 goal) {
        if (stairWork || !self.horizontalCollision || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)
                || !(self.getBbWidth() > 0.8f || self.getBbHeight() > 2.0f)) {
            return false;
        }
        Vec3 d = new Vec3(goal.x - self.getX(), 0, goal.z - self.getZ());
        if (d.lengthSqr() < 1e-4) {
            return false;
        }
        ServerLevel level = self.serverLevel();
        net.minecraft.world.phys.AABB box = self.getBoundingBox().move(d.normalize().scale(0.6)).inflate(0.05, -0.05, 0.05);
        int floorY = self.blockPosition().getY();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState st = level.getBlockState(p);
            if (p.getY() < floorY || st.isAir() || !st.getFluidState().isEmpty() || st.getDestroySpeed(level, p) < 0 || leftAlone(p, level.getGameTime())) {
                continue;
            }
            var shape = st.getCollisionShape(level, p);
            if (shape.isEmpty() || !shape.bounds().move(p).intersects(box)) {
                continue;
            }
            Equipment.select(self, Equipment.bestToolSlot(self, st));
            stop();
            lookAt(Vec3.atCenterOf(p));
            if (mine(p)) {
                resetStuck();
            }
            return true;
        }
        return false;
    }

    public boolean navigate(Vec3 goal, double arrive, boolean run) {
        Vec3 pos = self.position();
        walkGoal = goal;
        walkArrive = arrive;
        walkRun = run;
        walkAt = self.level().getGameTime();
        if (stuckCount >= 6 && breakPlug(goal)) {
            return false;
        }
        if (stuckCount >= 8 && breakBodyWay(goal)) {
            return false;
        }
        if (self.getAbilities().flying && com.rlclones.clone.BodyTraits.of(self).flies()) {
            lastGoal = goal; // a flying body goes straight there through the air (up over what is in the way)
            lastGoalTick = self.level().getGameTime();
            fly(goal);
            return horizontalDistance(pos, goal) <= arrive && Math.abs(pos.y - goal.y) < 2.0;
        }
        if (lastGoal == null || lastGoal.distanceToSqr(goal) > 16.0) {
            resetStuck(); // a new destination: earlier trouble elsewhere does not count
        }
        lastGoal = goal;
        lastGoalTick = self.level().getGameTime();
        if (boating.handle(goal, arrive)) {
            clearPath(); // (the way from before the ride: it led back across the water once the boat was picked up, and over again)
            return false;
        }
        if (self.isInWater() && goal.y < self.getY() - 0.8) {
            dive = true; // the goal (or prey) is below: swim down instead of bobbing at the surface
        }
        if (self.isFallFlying() || takeoffTicks > 0) {
            flightGoal = goal;
            return false;
        }
        if (horizontalDistance(pos, goal) > 28 && self.onGround() && Equipment.hasElytra(self) && Equipment.rocketSlot(self) >= 0
                && self.level().canSeeSky(self.blockPosition().above(2))) {
            flightGoal = goal;
            takeoffTicks = 1;
            clearPath();
            return false;
        }
        if (horizontalDistance(pos, goal) <= arrive && Math.abs(pos.y - goal.y) < 2.0) {
            clearPath();
            return true;
        }
        if ((stepFixCell != null || stuckCount >= 1) && mendHighStep(goal)) {
            return false; // a wall two blocks high in the way: a block is laid to make it two steps of one
        }
        if (repathTimer > 0) {
            if(path==null && pathGoal!=null && failedFrom!=null && failedRoutes.contains(BlockPos.containing(pathGoal)) && ((self.tickCount+self.getId())&3)==0
                    && !failedRoutes.blocked(self.level(),self.blockPosition(),BlockPos.containing(pathGoal),self.level().getGameTime()))repathTimer=0;
            else repathTimer--;
        }
        boolean goalMoved = pathGoal == null || pathGoal.distanceToSqr(goal) > 4.0;
        if (vainFrom != null && repathTimer <= VAIN_WAIT - 10 && (goalMoved || vainFrom.distManhattan(self.blockPosition()) > 2)) {
            vainFrom = null;
            repathTimer = 0;
        }
        if ((path == null || path.isDone() || goalMoved) && repathTimer <= 0 && (self.onGround() || self.isInWater())) {
            long pp = Prof.t();
            path = computePath(goal, arrive);
            Prof.add(Prof.PATHING, pp);
            // no way from the same spot to a goal that has not moved: the path finder would only say so again (1 s, 2 s, up to 4 s)
            BlockPos here = self.blockPosition();
            failedPaths = path == null && pathGoal != null && pathGoal.distanceToSqr(goal) <= 1.0 && here.equals(failedFrom) ? Math.min(failedPaths + 1, 3)
                    : path == null ? 1 : 0;
            failedFrom = path == null ? here : null;
            pathGoal = goal;
            // A way that ends where we already stand: asked for anew every half second, these were six tenths of all the time spent on ways.
            boolean vain = path != null && !path.canReach() && path.getEndNode() != null && path.getEndNode().asBlockPos().distManhattan(here) <= 2;
            vainFrom = vain ? here : null;
            repathTimer = path == null ? 20 << Math.max(0, failedPaths - 1) : vain ? VAIN_WAIT : 10;
        }
        Vec3 steer = goal;
        if (path != null && !path.isDone() && !(self.isInWater() && !path.canReach())) { // (in open water: straight for the goal)
            while (!path.isDone()) {
                Node n = path.getNextNode();
                Vec3 c = new Vec3(n.x + 0.5, n.y, n.z + 0.5);
                // swimming: path nodes may lie on the bottom while we float at the surface -> judge horizontally
                if (horizontalDistance(pos, c) < (lavaNear(new BlockPos(n.x, n.y, n.z)) ? 0.32 : 0.45) && (Math.abs(pos.y - n.y) < 1.2 || self.isInWater())) {
                    path.advance();
                } else {
                    break;
                }
            }
            if (!path.isDone()) {
                Node n = path.getNextNode();
                steer = new Vec3(n.x + 0.5, n.y, n.z + 0.5);
                if (n.y > Mth.floor(pos.y + 0.5) && self.onGround()) {
                    if(n.y<=Mth.floor(pos.y)+1)jump();else cancelJump();
                }
            }
        }
        moveToward(steer);
        boolean nearLava = self.onGround() && lavaNear(self.blockPosition());
        if (nearLava) {
            sneak(true); // lava beside the way: slowly and exactly, nodes taken at their middle - a careful player crouches and creeps past
            run = false;
        }
        sprint(run);
        if (self.isInWater()) {
            swimSteer = steer;
            swimGoal = goal;
        }
        if (steer.y > pos.y + 0.5 && self.isInWater()) {
            jump();
        }
        trackProgress(true);
        return false;
    }

    public void clearPath() {
        path = null;
        pathGoal = null;
    }

    private BlockPos stepFixCell;
    private int stepFixTicks;
    /** Two-high walls made climbable by a block laid at the foot (tests, soak). */
    public int stepsFixed;

    private boolean solidAt(BlockPos p) {
        ServerLevel level = self.serverLevel();
        return level.getFluidState(p).isEmpty() && !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /**
     * Stuck on the way to a goal that is not below us, with a wall two blocks high straight ahead (and air above it): nobody can jump that. We step back
     * one block and lay a block in the cell we stood in; the wall is then a step of one and a jump of one. True while at it.
     */
    private boolean mendHighStep(Vec3 goal) {
        if (!Config.get(Config.ALLOW_BLOCK_PLACING, true) || !self.onGround() || self.isInWater() || self.isPassenger()) {
            stepFixCell = null;
            return false;
        }
        Vec3 pos = self.position();
        if (stepFixCell == null) {
            if (goal.y < pos.y - 0.5) {
                return false;
            }
            Direction toGoal = Direction.getNearest(goal.x - pos.x, 0, goal.z - pos.z);
            BlockPos feet = self.blockPosition();
            BlockPos ahead = feet.relative(toGoal);
            if (!solidAt(ahead) || !solidAt(ahead.above()))return false;
            cancelJump();
            if (solidAt(ahead.above(2)) || solidAt(feet.above(2)) || Equipment.pillarBlockSlot(self) < 0) {
                return false; // not a two-high wall (or nothing to build with)
            }
            stepFixCell = feet.immutable();
            stepFixDir = toGoal;
            stepFixTicks = 0;
        }
        cancelJump();
        if (++stepFixTicks > 120) {
            stepFixCell = null;
            return false;
        }
        BlockPos back = stepFixCell.relative(stepFixDir.getOpposite());
        if (horizontalDistance(pos, Vec3.atBottomCenterOf(stepFixCell)) < 0.9) {
            if (solidAt(back) || !solidAt(back.below())) {
                stepFixCell = null;
                return false; // nowhere to step back to
            }
            moveToward(Vec3.atBottomCenterOf(back));
            return true;
        }
        Equipment.select(self, Equipment.pillarBlockSlot(self));
        if (placeBlockAt(stepFixCell)) {
            stepsFixed++;
            stepFixCell = null;
            resetStuck();
        }
        return true;
    }

    private Direction stepFixDir = Direction.NORTH;

    public void resetStuck() {
        stuckCount = 0;
        progressAnchor = null;
        progressTimer = 0;
        roundAnchor = null;
    }

    /** The path finder found no way to the goal just now (a gap, a wall): a known jump may be taken without waiting to get stuck. */
    public boolean noPath() {
        return failedPaths > 0;
    }

    /** Number of consecutive "no progress" periods while trying to move; options use this to give up. */
    /** For the soak log. */
    /** The way up (or not) since the air ran low: air left, place, rise, Jump, Stroke, swimming pose, looking for an air Pocket (the log of a drowning). */
    public final StringBuilder airLog = new StringBuilder();

    public String debug() {
        return "stuck=" + stuckCount + " goal=" + lastGoal + " path=" + (path == null ? null : path.getNextNodeIndex() + "/" + path.getNodeCount() + (path.canReach() ? "" : " partial") + " end="
                + (path.getEndNode() == null ? null : path.getEndNode().asBlockPos().toShortString())) + " failed=" + failedPaths + " repath=" + repathTimer;
    }

    public int stuckCount() {
        return stuckCount;
    }

    /** The way towards {@code goal}, as far as it goes. */
    @javax.annotation.Nullable
    public Path pathTowards(Vec3 goal) {
        return computePath(goal, 0.5);
    }

    /** A walkable path to {@code goal} (null if there is none that gets there). */
    @javax.annotation.Nullable
    public Path pathTo(Vec3 goal) {
        BlockPos target=BlockPos.containing(goal);
        if(failedProbes.blocked(self.level(),self.blockPosition(),target,self.level().getGameTime())){pathsSkipped++;return null;}
        Path p = computePath(goal, 0.5);
        if(p==null||!p.canReach()){failedProbes.remember(self.level(),self.blockPosition(),target,self.level().getGameTime(),40);return null;}
        failedProbes.forget(target);return p;
    }

    /**
     * The goal, or - where the land is not loaded that far - the last loaded spot on the way there. The path finder looks at the ground of its goal first:
     * on a trip into the unknown the whole server stood still until that chunk was generated (a tenth of a second and more, at every new search).
     */
    private BlockPos withinLoaded(ServerLevel level, BlockPos goal) {
        if (level.getChunkSource().getChunkNow(goal.getX() >> 4, goal.getZ() >> 4) != null) {
            return goal;
        }
        double dx = goal.getX() + 0.5 - self.getX();
        double dz = goal.getZ() + 0.5 - self.getZ();
        double all = Math.sqrt(dx * dx + dz * dz);
        for (double d = Math.min(all, 96); d > 0; d -= 8) { // (a search does not get further than 64 blocks anyway)
            int x = Mth.floor(self.getX() + dx * d / all);
            int z = Mth.floor(self.getZ() + dz * d / all);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
                return new BlockPos(x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            }
        }
        return self.blockPosition();
    }

    private Path computePath(Vec3 goal, double arrive) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        BlockPos goalPos = withinLoaded(level, BlockPos.containing(goal));
        int accuracy = Math.max(0, (int) Math.floor(arrive));
        if(accuracy!=failedAccuracy){failedRoutes.clear();failedAccuracy=accuracy;}
        if(failedRoutes.blocked(level,self.blockPosition(),goalPos,level.getGameTime())){pathsSkipped++;return null;}
        if (proxy == null || proxy.level() != level) {
            proxy = ModEntities.PATH_PROXY.get().create(level);
            if (proxy == null) {
                return null;
            }
        }
        Path shared = reuse(level, goalPos);
        if (shared != null) {
            pathsReused++;
            return shared;
        }
        proxy.moveTo(self.getX(), self.getY(), self.getZ(), self.getYRot(), 0f);
        proxy.setOnGround(true);
        Path made = proxy.getNavigation().createPath(goalPos, accuracy);
        pathsComputed++;
        if(made==null)failedRoutes.remember(level,self.blockPosition(),goalPos,level.getGameTime(),80);
        else failedRoutes.forget(goalPos);
        if (made != null && made.canReach() && made.getNodeCount() > 1) {
            java.util.List<Node> nodes = new java.util.ArrayList<>(made.getNodeCount());
            for (int i = 0; i < made.getNodeCount(); i++) {
                nodes.add(made.getNode(i));
            }
            RECENT.addFirst(new SharedPath(level.dimension(), goalPos, nodes, level.getGameTime()));
            while (RECENT.size() > 48) {
                RECENT.removeLast();
            }
        }
        return made;
    }

    /** A path some clone made lately to (nearly) the same goal that passes where we stand: the rest of it, instead of a search of our own. */
    private static final class SharedPath {
        final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim;
        final BlockPos goal;
        final java.util.List<Node> nodes;
        final long tick;
        final int minX,maxX,minY,maxY,minZ,maxZ;

        SharedPath(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim, BlockPos goal, java.util.List<Node> nodes, long tick) {
            this.dim = dim;
            this.goal = goal;
            this.nodes = nodes;
            this.tick = tick;
            int lx=Integer.MAX_VALUE,ly=Integer.MAX_VALUE,lz=Integer.MAX_VALUE;
            int hx=Integer.MIN_VALUE,hy=Integer.MIN_VALUE,hz=Integer.MIN_VALUE;
            for(int i=0;i<nodes.size()-1;i++){
                Node n=nodes.get(i);
                lx=Math.min(lx,n.x);hx=Math.max(hx,n.x);
                ly=Math.min(ly,n.y);hy=Math.max(hy,n.y);
                lz=Math.min(lz,n.z);hz=Math.max(hz,n.z);
            }
            minX=lx;maxX=hx;minY=ly;maxY=hy;minZ=lz;maxZ=hz;
        }
        boolean mayContain(Vec3 pos){
            return pathBoundsMayContain(pos.x,pos.y,pos.z,minX,maxX,minY,maxY,minZ,maxZ);
        }
    }

    public static boolean pathBoundsMayContain(double x,double y,double z,int minX,int maxX,int minY,int maxY,int minZ,int maxZ){
        return !(minX+.5-x>=1||maxX+.5-x<=-1
                ||minY-y>1||maxY-y< -1
                ||minZ+.5-z>=1||maxZ+.5-z<=-1);
    }

    private static final java.util.ArrayDeque<SharedPath> RECENT = new java.util.ArrayDeque<>();
    /** Searches done / searches saved by a path already made (tests, soak). */
    public static void clearSharedPaths(){RECENT.clear();}
    public static int pathsComputed;
    public static int pathsReused;

    @javax.annotation.Nullable
    private Path reuse(ServerLevel level, BlockPos goal) {
        long gt = level.getGameTime();
        Vec3 pos = self.position();
        for (java.util.Iterator<SharedPath> it = RECENT.iterator(); it.hasNext();) {
            SharedPath sp = it.next();
            if (gt - sp.tick > 80 || gt < sp.tick) {
                it.remove();
                continue;
            }
            if (sp.dim != level.dimension() || sp.goal.distManhattan(goal) > 3) {
                continue;
            }
            if(!sp.mayContain(pos))continue;
            for (int i = 0; i < sp.nodes.size() - 1; i++) {
                Node n = sp.nodes.get(i);
                if (Math.abs(n.x + 0.5 - pos.x) < 1.0 && Math.abs(n.z + 0.5 - pos.z) < 1.0 && Math.abs(n.y - pos.y) <= 1.0) {
                    java.util.List<Node> suffix=new java.util.ArrayList<>(sp.nodes.size()-i);
                    for(int j=i;j<sp.nodes.size();j++)suffix.add(sp.nodes.get(j));
                    return new Path(suffix,sp.goal,true);
                }
            }
        }
        return null;
    }

    private void trackProgress(boolean moving) {
        if (!moving) {
            return;
        }
        boolean climbing = self.onClimbable() || self.isInWater();
        if (progressAnchor == null) {
            progressAnchor = self.position();
            progressTimer = 0;
            footing = self.getY();
        }
        if (self.onGround() || climbing) {
            footing = self.getY(); // (the height last stood at: measured from the top of a hop the landing was "a block further", and who hopped at a wall was never stuck)
        }
        if (++progressTimer >= 20) {
            // hopping against a wall is no progress: only ground covered counts (or height gained on a ladder / swimming)
            Vec3 stands = new Vec3(self.getX(), footing, self.getZ());
            double moved = climbing ? self.position().distanceTo(progressAnchor) : horizontalDistance(stands, progressAnchor)
                    + Math.max(0, Math.abs(footing - progressAnchor.y) - 0.4);
            if (roundAnchor == null || stands.distanceTo(roundAnchor) > 1.5 || lastGoal == null || stands.distanceTo(lastGoal) < 2.5) {
                roundAnchor = stands;
                rounds = 0;
            } else {
                rounds++; // up a step and down it again, to and fro: for five seconds no further from the spot
            }
            boolean held = self instanceof com.rlclones.clone.ClonePlayer clone && clone.caught(); // (in a web half a block a second is good going)
            if (moved < (held ? 0.2 : 0.5) || rounds >= (held ? 15 : 5)) {
                stuckCount++;
                if (!atEdge && !noHop) {
                    jump(); // never hop forward at a deadly edge
                }
                path = null;
                if (vainFrom == null) {
                    repathTimer = 0;
                }
            } else {
                stuckCount = 0;
            }
            progressAnchor = stands;
            progressTimer = 0;
        }
    }

    public static double horizontalDistance(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ------------------------------------------------------------------ left click

    /** Eye-to-hitbox raycast along the current view direction, exactly like the crosshair. */
    public boolean canHit(Entity target) {
        double reach = self.getEntityReach();
        Vec3 eye = self.getEyePosition();
        AABB bb = target.getBoundingBox().inflate(target.getPickRadius());
        if (bb.contains(eye)) {
            return true;
        }
        Vec3 end = eye.add(self.getViewVector(1.0F).scale(reach));
        Optional<Vec3> hit = bb.clip(eye, end);
        if (hit.isEmpty()) {
            return false;
        }
        BlockHitResult block = self.level().clip(new ClipContext(eye, hit.get(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        return block.getType() == HitResult.Type.MISS;
    }

    /** Just hit, red still: for this half second nothing more can be done to it. */
    public static boolean red(Entity target) {
        return target instanceof net.minecraft.world.entity.LivingEntity e && e.hurtTime > 0 && e.isAlive();
    }

    /** The best weapon in hand; true when it is ready for a full blow (one drawn this very tick hits like a fist: what it adds counts from the next one). */
    public boolean swordReady() {
        int weapon = Equipment.bestWeaponSlot(self);
        boolean held = weapon < 0 || self.getMainHandItem() == self.getInventory().getItem(weapon);
        Equipment.select(self, weapon);
        return held && self.getAttackStrengthScale(0.5f) >= 0.9f;
    }

    public boolean withinReach(Entity target) {
        return self.getEyePosition().distanceTo(closestPoint(target.getBoundingBox(), self.getEyePosition())) <= self.getEntityReach();
    }

    public static Vec3 closestPoint(AABB bb, Vec3 p) {
        return new Vec3(Mth.clamp(p.x, bb.minX, bb.maxX), Mth.clamp(p.y, bb.minY, bb.maxY), Mth.clamp(p.z, bb.minZ, bb.maxZ));
    }

    /** Blows struck by all clones, and those of them that took nothing off (soak). */
    public static int blows, vainBlows;

    public void attack(Entity target) {
        self.resetLastActionTime();
        if (com.rlclones.clone.CloneMobs.bodyStrike(self, target)) {
            self.resetAttackStrengthTicker();
        } else {
            float before = target instanceof net.minecraft.world.entity.LivingEntity e ? e.getHealth() + e.getAbsorptionAmount() : 0;
            self.attack(target);
            blows++;
            if (target instanceof net.minecraft.world.entity.LivingEntity e && e.getHealth() + e.getAbsorptionAmount() >= before) {
                vainBlows++;
            }
        }
        self.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * Mine a block with the held item, one tick at a time, at vanilla survival speed.
     *
     * @return true when the block is gone
     */
    /** Why the last mining tick did not get on (for diagnostics). */
    /** Plain reason kept for compatibility; numeric details are formatted on demand. */
    public String mineDebug = "";
    private double mineDebugNumber;
    public String mineDebug(){
        return ("far".equals(mineDebug)||"progress".equals(mineDebug))
                ? mineDebug+" "+String.format("%.2f",mineDebugNumber) : mineDebug;
    }

    /** A block standing between our eyes and {@code pos} (gravel that fell in the way...), or null if the view is clear. */
    @javax.annotation.Nullable
    public BlockPos obstruction(BlockPos pos) {
        ServerLevel level = self.serverLevel();
        Vec3 eye = self.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, visiblePoint(level, eye, pos), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos) ? hit.getBlockPos().immutable() : null;
    }

    /** Blocks a real player put down (a step, a bridge, a wall): the clones leave them be for half an hour. Position -> game time. */
    public static final java.util.Map<BlockPos, Long> PLAYER_PLACED = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long PLAYER_PLACED_FOR = 36000;

    /**
     * A block a player put down lately is not for the stair-menders and plug-breakers to dig out again (the player's step). Ordinary mining
     * (an ore with a block in front of it) is not held back by this.
     */
    public static boolean leftAlone(BlockPos pos, long now) {
        Long placed = PLAYER_PLACED.get(pos);
        if (placed == null) {
            return false;
        }
        if (now - placed >= PLAYER_PLACED_FOR) {
            PLAYER_PLACED.remove(pos);
            return false;
        }
        return true;
    }

    /** Treads of staircases this clone has dug a hole in (ore taken out of them) and must fill. */
    public final java.util.ArrayDeque<BlockPos> repairs = new java.util.ArrayDeque<>();
    public final java.util.Set<BlockPos> deferredWorkRepairs=new java.util.LinkedHashSet<>();
    private boolean clearingWork;
    private BlockPos accessGoal,accessBlock;
    private int accessTicks,accessBlocks;
    public int workBlocksCleared;
    public BlockPos lastWorkBlockCleared;
    public void finishWorkAccess(){for(var p:deferredWorkRepairs)if(!repairs.contains(p))repairs.add(p);deferredWorkRepairs.clear();accessGoal=accessBlock=null;accessTicks=accessBlocks=0;}
    public boolean canClearWorkBlock(BlockPos p) {
        var level=self.serverLevel();var state=level.getBlockState(p);
        boolean terrain=state.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)||state.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)
                ||state.is(net.minecraft.tags.BlockTags.DIRT)||state.is(net.minecraft.tags.BlockTags.SAND)||state.is(net.minecraft.tags.BlockTags.LOGS)||state.is(net.minecraft.tags.BlockTags.LEAVES)
                ||state.is(net.minecraftforge.common.Tags.Blocks.ORES)||state.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)||state.is(net.minecraft.world.level.block.Blocks.COBBLED_DEEPSLATE)
                ||state.is(net.minecraft.world.level.block.Blocks.MOSSY_COBBLESTONE)||state.is(net.minecraft.world.level.block.Blocks.GRAVEL)||state.is(net.minecraft.world.level.block.Blocks.CALCITE);
        if(!terrain||!com.rlclones.clone.CloneMobs.canUseHands(self)||!Config.get(Config.ALLOW_BLOCK_BREAKING,true)||state.isAir()||state.hasBlockEntity()||state.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)
                ||state.is(net.minecraft.tags.BlockTags.DOORS)||state.is(net.minecraft.tags.BlockTags.BEDS)||state.is(net.minecraft.tags.BlockTags.FENCES)
                ||state.is(net.minecraft.tags.BlockTags.PLANKS)||state.getDestroySpeed(level,p)<0||state.getDestroySpeed(level,p)>=50
                ||!Equipment.canHarvest(self,state)||BlockClaims.takenByOther(level,p,self.getUUID(),level.getGameTime())||!state.getFluidState().isEmpty())return false;
        if(p.getY()<self.getBlockY() || self.getEyePosition().distanceToSqr(Vec3.atCenterOf(p))>BLOCK_REACH*BLOCK_REACH)return false;
        for(Direction d:Direction.values())if(!level.getFluidState(p.relative(d)).isEmpty())return false;
        if(level.getBlockState(p.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock)return false;
        var bases=com.rlclones.clone.Bases.get(self.getServer());
        if((bases.isStairTread(level.dimension(),p)||bases.nearest(level.dimension(),Vec3.atCenterOf(p),8)!=null)
                &&(!Config.get(Config.ALLOW_BLOCK_PLACING,true)||Equipment.pillarBlockSlot(self)<0||deferredWorkRepairs.size()>=6))return false;
        return level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new net.minecraft.world.phys.AABB(p.above()).deflate(.02),e->e!=self&&e.isAlive()&&Math.abs(e.getY()-p.getY()-1)<.2).isEmpty();
    }
    /** A visible enemy behind a window is a specific combat opening, not a general permission to demolish a base. */
    public boolean canBreachGlass(BlockPos p) {
        if (p == null || !com.rlclones.clone.CloneMobs.canUseHands(self)
                || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) return false;
        var level = self.serverLevel();
        if (!level.hasChunkAt(p)) return false;
        BlockState state = level.getBlockState(p);
        boolean glass = state.getBlock() instanceof net.minecraft.world.level.block.AbstractGlassBlock
                || state.is(net.minecraft.world.level.block.Blocks.GLASS_PANE)
                || state.getBlock() instanceof net.minecraft.world.level.block.StainedGlassPaneBlock;
        if (!glass || state.hasBlockEntity() || !state.getFluidState().isEmpty()
                || state.getDestroySpeed(level, p) < 0 || p.getY() < self.getBlockY()
                || !self.mayInteract(level, p) || self.blockActionRestricted(level, p, self.gameMode.getGameModeForPlayer())
                || BlockClaims.takenByOther(level, p, self.getUUID(), level.getGameTime())) return false;
        for (Direction d : Direction.values()) if (!level.getFluidState(p.relative(d)).isEmpty()) return false;
        if (level.getBlockState(p.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock) return false;
        return level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new AABB(p.above()).deflate(.02), e -> e != self && e.isAlive() && Math.abs(e.getY()-p.getY()-1)<.2).isEmpty();
    }

    /** Collision ray, not the visual ray: transparent windows still block a melee attack. */
    public BlockPos combatGlassBetween(Entity enemy) {
        if (enemy == null || enemy.level() != self.level()) return null;
        for (Vec3 end : new Vec3[]{enemy.getEyePosition(), enemy.getBoundingBox().getCenter(),
                enemy.position().add(0,.3,0)}) {
            var hit = self.level().clip(new ClipContext(self.getEyePosition(), end,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
            if (hit.getType() == HitResult.Type.BLOCK && canBreachGlass(hit.getBlockPos()))
                return hit.getBlockPos().immutable();
        }
        return null;
    }

    /** Only a known work destination, never a general license to tunnel through the world. */
    public boolean clearWorkObstruction(Vec3 destination,BlockPos protectedTarget) {
        if(self.position().distanceToSqr(destination)>64)return false;
        var key=BlockPos.containing(destination);
        if(accessGoal!=null&&!key.equals(accessGoal))finishWorkAccess();
        BlockPos p=accessBlock;
        // (chosen from where we stood then: once something else is in front of it, mine() could only stare at it until the time is up)
        if(p==null||self.level().getBlockState(p).isAir()||obstruction(p)!=null) {
            var hit=self.level().clip(new ClipContext(self.getEyePosition(),destination,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,self));
            if(hit.getType()!=HitResult.Type.BLOCK||hit.getBlockPos().equals(protectedTarget)) {
                if(!self.horizontalCollision && stuckCount==0)return false;
                Vec3 feet=self.position().add(0,.3,0);
                hit=self.level().clip(new ClipContext(feet,new Vec3(destination.x,feet.y,destination.z),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,self));
                if(hit.getType()!=HitResult.Type.BLOCK||hit.getBlockPos().equals(protectedTarget))return false;
            }
            p=hit.getBlockPos().immutable();
        }
        if(!canClearWorkBlock(p)){accessBlock=null;return false;}
        accessGoal=key;accessBlock=p;
        if ((++accessTicks > 180 && !miningCommitted(p)) || accessBlocks >= 8) return false;
        var bases=com.rlclones.clone.Bases.get(self.getServer());boolean restore=bases.isStairTread(self.level().dimension(),p)||bases.nearest(self.level().dimension(),Vec3.atCenterOf(p),8)!=null;
        stop();cancelJump();Equipment.select(self,Equipment.bestToolSlot(self,self.level().getBlockState(p)));
        clearingWork=true;
        try{if(mine(p)){accessBlock=null;accessBlocks++;workBlocksCleared++;lastWorkBlockCleared=p.immutable();if(restore)deferredWorkRepairs.add(p.immutable());clearPath();resetStuck();}}
        finally{clearingWork=false;}
        return true;
    }


    /** Set while the stair work runs (it digs the stairs; every other mining leaves their treads alone). */
    public boolean stairWork;

    private BlockPos treadAsked;
    private long treadAskedAt;
    private boolean treadAnswer;

    /** Is this block a step of one of the stairs? (Asked every tick while digging, and there can be hundreds of stairs: the answer holds for half a second.) */
    private boolean isTread(BlockPos pos) {
        if (!pos.equals(treadAsked) || lastMineCall - treadAskedAt >= 10) {
            treadAsked = pos.immutable();
            treadAskedAt = lastMineCall;
            treadAnswer = com.rlclones.clone.Bases.get(self.getServer()).isStairTread(self.level().dimension(), pos);
        }
        return treadAnswer;
    }

    public boolean mine(BlockPos pos) {
        if (self.level().getGameTime() - roofAt <= 1 && roofAt != Long.MIN_VALUE) {
            return false; // digging for air
        }
        if (!com.rlclones.clone.CloneMobs.canUseHands(self)) {
            mineDebug = "no hands";
            return false;
        }
        lastMineCall=self.level().getGameTime();
        if(BlockClaims.takenByOther(self.level(),pos,self.getUUID(),lastMineCall)) {
            resetMining();mineDebug="occupied by another miner";return false;
        }
        ServerLevel level = self.serverLevel();
        BlockState state = level.getBlockState(pos);
        if (state.is(net.minecraft.world.level.block.Blocks.SPAWNER) && Spawners.ofBlazes(level.getBlockEntity(pos))) {
            mineDebug = "a cage of blazes is kept";
            return false;
        }
        boolean repairingTread = !stairWork && self.getServer() != null && isTread(pos);
        if (repairingTread && (!clearingWork && !state.is(net.minecraftforge.common.Tags.Blocks.ORES)
                || !Config.get(Config.ALLOW_BLOCK_PLACING, true) || Equipment.pillarBlockSlot(self) < 0
                || !repairs.isEmpty())) {
            mineDebug = "stair tread: keep intact until it can be restored";
            return false;
        }
        if (state.isAir()) {
            resetMining();
            return true;
        }
        if (state.requiresCorrectToolForDrops() && !self.getMainHandItem().isCorrectToolForDrops(state) && !self.isCreative()) {
            // no pickaxe that does it in the hand: take one that does, else dig by hand (a sword is not worn down on rock)
            int tool = Equipment.bestToolSlot(self, state);
            if (tool < 0 && state.is(net.minecraftforge.common.Tags.Blocks.ORES) && !self.isInWall()) {
                mineDebug = "no pickaxe for " + state.getBlock().getName().getString(); // an ore broken without the tool drops nothing: left alone
                resetMining();
                return false;
            }
            Equipment.select(self, tool >= 0 ? tool : Equipment.bareSlot(self));
        }
        if (!pos.equals(breakingPos) || breakingLevel!=level || breakingState != state) {
            resetMining();
            breakingPos = pos.immutable();
            breakingLevel = level;
            breakingState = state;
        }
        if (self.isInWater() && !self.isPassenger() && !self.getAbilities().flying && dryFootingFor(pos)) {
            return false;
        }
        Vec3 eye = self.getEyePosition();
        Vec3 blockCenter = Vec3.atCenterOf(pos);
        double distance = eye.distanceTo(blockCenter);
        if (distance > BLOCK_REACH) {
            lookAt(blockCenter);
            mineDebug = "far";mineDebugNumber=distance;
            return false;
        }
        // aim at a part of the block we can actually see (a floor block seen at a flat angle shows only its top)
        lookAt(visiblePoint(level, eye, pos));
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(self.getViewVector(1.0F).scale(BLOCK_REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) {
            mineDebug = "aim " + hit.getType() + " " + (hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos().subtract(pos).toShortString()
                    + " " + level.getBlockState(hit.getBlockPos()) : "") + " from " + self.blockPosition().subtract(pos).toShortString()
                    + " yaw=" + (int) self.getYRot() + " pitch=" + (int) self.getXRot();
            if (hit.getType() == HitResult.Type.BLOCK && self.getBoundingBox().intersects(new AABB(hit.getBlockPos()))) {
                pluck(hit.getBlockPos()); // a torch in our own cell: with the eyes in it every look ended there, and nothing was ever dug
            }
            return false;
        }
        if (!self.mayInteract(level, pos) || self.blockActionRestricted(level, pos, self.gameMode.getGameModeForPlayer())) {
            mineDebug = "not allowed";
            return false;
        }
        if(!BlockClaims.active(level,pos,self,lastMineCall)){resetMining();mineDebug="occupied by another miner";return false;}
        mineDebug = "progress";mineDebugNumber=breakProgress;
        self.resetLastActionTime();
        float progress = state.getDestroyProgress(self, level, pos);
        // Vanilla treats progress >= 1 as instant breaking. Zero-hardness blocks
        // (grass, flowers, torches...) may legitimately return positive infinity.
        boolean instant = progress >= 1.0F;
        // A denied/invalid break must not create a stage-zero crack or leave
        // a stale mining claim. Positive infinity is a valid instant break.
        if (!instant && (!(progress > 0.0F) || !Float.isFinite(progress))) {
            resetMining();
            mineDebug = "no valid breaking progress";
            mineDebugNumber = 0;
            return false;
        }
        if (instant) {
            breakProgress = 1.0F;
            mineDebug = "instant break";
        } else {
            breakProgress += progress;
        }
        mineStep = progress;
        lastProgressAt = lastMineCall;
        if (mineStand == null) {
            mineStand = self.position();
        }
        if (instant || self.tickCount % 4 == 0) {
            self.swing(InteractionHand.MAIN_HAND);
        }
        if (!instant && breakProgress < 1.0F) {
            int stage = (int) (breakProgress * 10.0F);
            if (stage != breakStage) {
                level.destroyBlockProgress(self.getId(), pos, Math.min(stage, 9));
                breakStage = stage;
            }
        }
        if (breakProgress >= 1.0F) {
            level.destroyBlockProgress(self.getId(), pos, -1);
            self.gameMode.destroyBlock(pos);
            wayMayHaveOpened();
            boolean removed = level.getBlockState(pos).isAir() || !level.getBlockState(pos).is(state.getBlock());
            if (removed && self instanceof com.rlclones.clone.ClonePlayer clone && clone.controller() != null)
                clone.controller().onConfirmedMining(state, pos);
            if (repairingTread && removed && !repairs.contains(pos)) {
                if(clearingWork)deferredWorkRepairs.add(pos.immutable());else repairs.add(pos.immutable()); // a hole in a staircase's tread: filled with a block of no worth, so the stairs keep their shape
            }
            resetMining();
            if (state.is(net.minecraftforge.common.Tags.Blocks.ORES) && self instanceof com.rlclones.clone.ClonePlayer cp && cp.controller() != null) {
                cp.controller().perception().noteVein(pos); // the rest of the vein is looked for at once, whoever broke the first
            }
            return removed;
        }
        return false;
    }

    /** A leaf block the line of sight to {@code pos} meets first (a player breaks it to get at the log behind it), or null. */
    @javax.annotation.Nullable
    public BlockPos blockingLeaf(BlockPos pos) {
        ServerLevel level = self.serverLevel();
        Vec3 eye = self.getEyePosition();
        Vec3 to = Vec3.atCenterOf(pos);
        Vec3 side = to.subtract(eye).cross(new Vec3(0, 1, 0)).normalize().scale(0.05);
        // (a hair to either side as well: seen cornerwise the straight line runs along the edge between the log and a leaf, and the look ended on the leaf)
        for (Vec3 p : new Vec3[]{to, to.add(side), to.subtract(side)}) {
            BlockHitResult hit = level.clip(new ClipContext(eye, p, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
            if (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos)
                    && level.getBlockState(hit.getBlockPos()).getBlock() instanceof net.minecraft.world.level.block.LeavesBlock) {
                return hit.getBlockPos();
            }
        }
        return null;
    }

    private int dryTicks;
    private BlockPos drySpot;
    /** Where we stood when we began on this block. */
    private Vec3 mineStand;

    /** Water one can stand in with the head out: who digs there stands (afloat digging is five times slower, and every hop was carried off by the stream). */
    private boolean wading() {
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.01, self.getZ());
        BlockPos floor = water(feet) ? feet : feet.below();
        return !water(floor.above()) && self.level().getBlockState(floor.below()).isFaceSturdy(self.level(), floor.below(), Direction.UP);
    }

    /**
     * R-22: digging in water is 5x slower, afloat another 5x. Step to a dry spot in reach of {@code pos} (solid floor, feet and
     * head out of the water); with none, sink to the bottom (standing is 5x, not 25x). True while it is moving us.
     * ponytail: no re-ranking of ore targets by wet standing spots; add if clones still dig wet a lot.
     */
    private boolean dryFootingFor(BlockPos pos) {
        if (++dryTicks > 80) {
            return false; // tried long enough: just dig
        }
        BlockPos feet = self.blockPosition();
        if (dryTicks == 1 || drySpot != null && !self.level().getFluidState(drySpot).isEmpty()) { // (the water runs on)
            drySpot = drySpot(pos, feet);
        }
        BlockPos best = drySpot;
        if (best != null) {
            moveToward(Vec3.atBottomCenterOf(best));
            if (best.getY() > feet.getY()) {
                jump();
            }
            return true;
        }
        if (wading() || !self.onGround() && !water(feet.above(2))) {
            return false; // head out of it with a floor under us, or at the surface with nothing under: dig
        }
        if (!self.onGround()) {
            dive(); // (down to stand on something, but not past the end of the breath)
            return true;
        }
        return false;
    }

    @javax.annotation.Nullable
    private BlockPos drySpot(BlockPos pos, BlockPos feet) {
        ServerLevel level = self.serverLevel();
        Vec3 target = Vec3.atCenterOf(pos);
        BlockPos best = null;
        double bestD = 1e9;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos c = feet.offset(dx, dy, dz);
                    if (c.equals(pos) || c.above().equals(pos) || !level.getBlockState(c.below()).isFaceSturdy(level, c.below(), Direction.UP)
                            || !level.getBlockState(c).getCollisionShape(level, c).isEmpty() || !level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty()
                            || !level.getFluidState(c).isEmpty() || !level.getFluidState(c.above()).isEmpty()
                            || Vec3.atCenterOf(c).add(0, 0.62, 0).distanceTo(target) > BLOCK_REACH - 0.3) {
                        continue;
                    }
                    double d = c.distSqr(feet);
                    if (d < bestD) {
                        bestD = d;
                        best = c;
                    }
                }
            }
        }
        // (one behind the very wall we dig in is none: four seconds of pushing against it)
        Path way = best == null ? null : pathTo(Vec3.atBottomCenterOf(best));
        return way != null && way.getNodeCount() <= Math.sqrt(bestD) + 3 ? best : null;
    }

    private static final double[][] FACE_POINTS = {{0, 0, 0}, {0, 0.45, 0}, {0.45, 0, 0}, {-0.45, 0, 0}, {0, 0, 0.45}, {0, 0, -0.45}, {0, -0.45, 0}};

    private Vec3 visiblePoint(ServerLevel level, Vec3 eye, BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        for (double[] o : FACE_POINTS) {
            Vec3 p = c.add(o[0], o[1], o[2]);
            if (eye.distanceTo(p) > BLOCK_REACH) {
                continue;
            }
            BlockHitResult hit = level.clip(new ClipContext(eye, p, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
                return p;
            }
        }
        return c;
    }

    public void resetMining() {
        dryTicks = 0;
        mineStand = null;
        if (breakingPos != null && breakingLevel!=null) {
            if(breakStage>=0)breakingLevel.destroyBlockProgress(self.getId(),breakingPos,-1);
            BlockClaims.releaseActive(breakingLevel,breakingPos,self.getUUID());
        }
        breakingLevel=null;
        breakingState=null;
        lastProgressAt=Long.MIN_VALUE;
        breakingPos = null;
        breakProgress = 0;
        breakStage = -1;
    }

    // ------------------------------------------------------------------ right click

    public boolean useHeldItem(InteractionHand hand) {
        ItemStack stack = self.getItemInHand(hand);
        if (stack.isEmpty()) {
            return false;
        }
        self.resetLastActionTime();
        InteractionResult r = self.gameMode.useItem(self, self.level(), stack, hand);
        return r.consumesAction() || self.isUsingItem();
    }

    /**
     * Place the held block at {@code target} by right-clicking a face of an adjacent solid block, exactly as a
     * player builds (supports walls and roofs). Returns true if the block is there afterwards.
     */
    /** In the way into a portal: no place for a chest, a table or a furnace, which nobody digs away (soak: fifteen clones stood before one for 5000 ticks). */
    public static boolean atPortal(net.minecraft.world.level.Level level, BlockPos at) {
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 1, 2))) {
            if (level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.NETHER_PORTAL)) {
                return true;
            }
        }
        return false;
    }

    public boolean placeBlockAt(BlockPos target) {
        if (!com.rlclones.clone.CloneMobs.canUseHands(self)) {
            return false;
        }
        ServerLevel level = self.serverLevel();
        if (self.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem held
                && (held.getBlock() instanceof net.minecraft.world.level.block.EntityBlock || held.getBlock() instanceof net.minecraft.world.level.block.CraftingTableBlock) && atPortal(level, target)) {
            return false;
        }
        BlockState cur = level.getBlockState(target);
        if (!cur.canBeReplaced() && !cur.isAir() && cur.getDestroySpeed(level, target) == 0f && cur.getCollisionShape(level, target).isEmpty() && !cur.hasBlockEntity()
                && Config.get(Config.ALLOW_BLOCK_BREAKING, true) && self.getEyePosition().distanceTo(Vec3.atCenterOf(target)) <= BLOCK_REACH) {
            self.gameMode.destroyBlock(target); // a torch (a flower, a lever...) where the block should go: taken out by hand first, the block comes next time
            return false;
        }
        if (!cur.canBeReplaced()) {
            return false;
        }
        if (self.getBoundingBox().intersects(new AABB(target))) {
            return false;
        }
        if (level.getBlockState(target.below()).getBlock() instanceof net.minecraft.world.level.block.ChestBlock
                || level.getBlockState(target.below()).getBlock() instanceof net.minecraft.world.level.block.BarrelBlock) {
            return false; // never on top of a chest or barrel: it could not be opened any more
        }
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};
        for (Direction toSupport : order) {
            BlockPos support = target.relative(toSupport);
            BlockState st = level.getBlockState(support);
            if (st.canBeReplaced() || st.getCollisionShape(level, support).isEmpty()) {
                continue;
            }
            Direction face = toSupport.getOpposite();
            Vec3 hitVec = Vec3.atCenterOf(support).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            if (self.getEyePosition().distanceTo(hitVec) > BLOCK_REACH) {
                continue;
            }
            lookAt(hitVec);
            self.resetLastActionTime();
            wayMayHaveOpened();
            boolean crouched = self.isShiftKeyDown();
            self.setShiftKeyDown(true); // (or a crafting table opens, and nothing is ever put on it)
            InteractionResult r = self.gameMode.useItemOn(self, level, self.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(hitVec, face, support, false));
            self.setShiftKeyDown(crouched);
            if (r.consumesAction()) {
                self.swing(InteractionHand.MAIN_HAND);
            }
            if (!level.getBlockState(target).canBeReplaced()) {
                return true;
            }
        }
        return false;
    }

    /** Right-click face {@code face} of {@code against} with the main hand item, looking straight at it (ladders, torches on walls). */
    public boolean useOnFace(BlockPos against, Direction face) {
        Vec3 hit = Vec3.atCenterOf(against).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        Vec3 eye = self.getEyePosition();
        double dx = hit.x - eye.x;
        double dy = hit.y - eye.y;
        double dz = hit.z - eye.z;
        float yaw = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setXRot(Mth.clamp(pitch, -89f, 89f));
        self.resetLastActionTime();
        wayMayHaveOpened();
        InteractionResult r = self.gameMode.useItemOn(self, self.level(), self.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, face, against, false));
        if (r.consumesAction()) {
            self.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        return false;
    }

    /** The cell a block goes into when pillaring up from here: above the block that holds us, which on an edge is not the one below the middle of our feet. */
    public BlockPos pillarBase() {
        BlockPos feet = self.blockPosition();
        BlockPos base = self.level().getBlockState(feet.below()).isAir() ? self.getOnPos().above() : feet;
        if (!self.level().getBlockState(base).canBeReplaced()) {
            pluck(base); // (no block goes where a torch stands: hop after hop for nothing)
        }
        return base;
    }

    /** A torch (a flower, a lever) in a cell of ours is taken out by hand. */
    private boolean pluck(BlockPos p) {
        BlockState st = self.level().getBlockState(p);
        if (st.isAir() || st.getDestroySpeed(self.level(), p) != 0 || !st.getCollisionShape(self.level(), p).isEmpty() || st.hasBlockEntity()
                || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || !self.mayInteract(self.level(), p) || !self.gameMode.destroyBlock(p)) {
            return false;
        }
        self.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    /** Right-click the top face of {@code against} with the main hand item (e.g. placing a block on it). */
    public boolean useOnTopFace(BlockPos against) {
        if (self.level().getBlockState(against).isAir()) {
            return false; // (nobody can click on air: the game would put the block there instead of on top of it)
        }
        ItemStack stack = self.getMainHandItem();
        BlockHitResult hit = new BlockHitResult(new Vec3(against.getX() + 0.5, against.getY() + 1.0, against.getZ() + 0.5), Direction.UP, against, false);
        self.resetLastActionTime();
        wayMayHaveOpened();
        InteractionResult r = self.gameMode.useItemOn(self, self.level(), stack, InteractionHand.MAIN_HAND, hit);
        if (r.consumesAction()) {
            self.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        return false;
    }

    private void openDoorAhead() {
        if (!com.rlclones.clone.CloneMobs.canUseHands(self)) {
            return;
        }
        if (!self.horizontalCollision && stuckCount < 2) {
            return; // (a pressure plate that did not fire leaves the door shut and the clone standing before it: stuck counts as well as bumping)
        }
        Direction facing = Direction.fromYRot(self.getYRot());
        Direction toGoal = lastGoal == null ? facing : Direction.getNearest(lastGoal.x - self.getX(), 0, lastGoal.z - self.getZ());
        for (Direction d : new Direction[]{null, facing, toGoal, toGoal.getClockWise(), toGoal.getCounterClockWise(), toGoal.getOpposite()}) {
            for (int dy = 0; dy <= 1; dy++) {
                // (d == null: the door fell shut round us in the doorway, the automatic door's plate is out of reach)
                BlockPos p = d == null ? self.blockPosition().above(dy) : self.blockPosition().relative(d).above(dy);
                BlockState st = self.level().getBlockState(p);
                boolean door = st.getBlock() instanceof DoorBlock && st.is(BlockTags.WOODEN_DOORS);
                boolean gate = st.getBlock() instanceof FenceGateBlock;
                if ((door || gate) && st.hasProperty(BlockStateProperties.OPEN) && !st.getValue(BlockStateProperties.OPEN)) {
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(p), d == null ? facing.getOpposite() : d.getOpposite(), p, false);
                    self.gameMode.useItemOn(self, self.level(), self.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
                    self.swing(InteractionHand.MAIN_HAND);
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ elytra

    public boolean isFlying() {
        return self.isFallFlying() || takeoffTicks > 0;
    }

    private void flight() {
        if (rocketCooldown > 0) {
            rocketCooldown--;
        }
        // reflex: falling with an elytra -> open it (a player presses jump in mid-air)
        if (!self.isFallFlying() && takeoffTicks == 0 && !self.onGround() && !self.isInWater() && self.fallDistance > 4.0F
                && Equipment.hasElytra(self)) {
            Equipment.equipElytra(self);
            self.tryToStartFallFlying();
        }
        if (takeoffTicks > 0) {
            takeoffTicks++;
            Equipment.equipElytra(self);
            float yaw = flightGoal == null ? self.getYRot() : yawTo(flightGoal);
            lookAngles(yaw, -35f);
            if (self.onGround() && takeoffTicks < 5) {
                jump = true;
            } else if (!self.onGround() && !self.isFallFlying() && self.tryToStartFallFlying()) {
                if (freeAhead(yaw, -35f, 30.0) >= 30.0) {
                    fireRocket(); // (not at a wall: the boost would only put us into it)
                }
                takeoffTicks = 0;
            }
            if (takeoffTicks > 25) {
                takeoffTicks = 0;
            }
            return;
        }
        if (!self.isFallFlying()) {
            if (self.onGround()) {
                flightGoal = null;
            }
            return;
        }
        if (flightGoal == null) {
            lookAngles(self.getYRot(), 12f); // plain glide down
            return;
        }
        Vec3 pos = self.position();
        double h = horizontalDistance(pos, flightGoal);
        float pitch;
        float yaw = yawTo(flightGoal);
        double clear = freeAhead(yaw, 0f, 28.0);
        if (clear < 28.0 && h >= 14) {
            // a hill / wall / tree line ahead: no more rockets, climb over it, or turn to the side that is open (a rocket at a wall is a wall)
            double left = freeAhead(yaw - 55f, 0f, 28.0);
            double right = freeAhead(yaw + 55f, 0f, 28.0);
            if (clear < 12.0 && Math.max(left, right) > clear + 6.0) {
                yaw += left > right ? -55f : 55f;
            }
            pitch = clear < 12.0 ? -40f : -20f;
        } else if (h < 14) {
            pitch = 40f; // come down to land
        } else {
            double wantAlt = flightGoal.y + Math.min(30.0, h * 0.25);
            pitch = (float) Mth.clamp((pos.y - wantAlt) * 2.0, -30.0, 30.0);
            if (self.getDeltaMovement().length() < 0.9 && rocketCooldown <= 0 && Equipment.rocketSlot(self) >= 0) {
                fireRocket();
            }
        }
        lookAngles(yaw, pitch);
    }

    /** How far (up to {@code max}) the way is clear for the eyes along this yaw / pitch: the first solid block ends it. */
    private double freeAhead(float yaw, float pitch, double max) {
        Vec3 eye = self.getEyePosition();
        Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(eye, eye.add(dir.scale(max)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation().distanceTo(eye) : max;
    }

    private void fireRocket() {
        int slot = Equipment.rocketSlot(self);
        if (slot < 0) {
            return;
        }
        Equipment.select(self, slot);
        if (useHeldItem(InteractionHand.MAIN_HAND)) {
            rocketCooldown = 30;
        }
    }

    private float yawTo(Vec3 p) {
        return (float) Math.toDegrees(Mth.atan2(p.z - self.getZ(), p.x - self.getX())) - 90.0F;
    }

    // ------------------------------------------------------------------ apply

    private boolean water(BlockPos p) {
        return self.level().getFluidState(p).is(net.minecraft.tags.FluidTags.WATER);
    }

    /**
     * Swim like a player rather than bob at the surface: in open water with somewhere to go, sprint-swim just under
     * the surface (or down towards a goal below), the body following where it looks. Up for air when it runs low,
     * and the old way (head up, jumping) for the last stretch onto a shore.
     */
    private boolean swimStroke() {
        if (swimSteer == null || swimGoal == null || moveDir == null || !self.isInWater() || self.isPassenger() || self.isInLava() || sneak
                || self.isUsingItem() || self.getAbilities().flying || escapeTicks > 0 || self.level().getGameTime() < strokeOffUntil) {
            return false;
        }
        if (self.getFoodData().getFoodLevel() <= 6 && !self.getAbilities().mayfly) {
            return false; // too hungry to sprint
        }
        if (comingUp() && !self.hasEffect(MobEffects.WATER_BREATHING) && !self.canBreatheUnderwater()) {
            return false; // up for air
        }
        if (horizontalDistance(self.position(), swimGoal) < 3.0 && swimGoal.y > self.getY() - 0.5) {
            return false; // nearly there and it is up on the shore: climb out
        }
        if (swimSteer.y > self.getY() + 0.5 && horizontalDistance(self.position(), swimSteer) < 1.5) {
            return false; // the path climbs out right here
        }
        BlockPos feet = self.blockPosition();
        return water(feet) && (water(feet.below()) || water(feet.above()));
    }

    /** Pitch for a swimming stroke: towards the goal when it is below, else to stay a little under the surface. */
    private float swimPitch() {
        BlockPos feet = self.blockPosition();
        int top = feet.getY();
        while (top < feet.getY() + 6 && water(new BlockPos(feet.getX(), top + 1, feet.getZ()))) {
            top++;
        }
        double wantY = swimGoal.y < self.getY() - 0.8 ? Math.max(swimSteer.y, swimGoal.y) : top + 1 - 1.4;
        double dy = wantY - self.getY();
        double horiz = Math.max(1.0, horizontalDistance(self.position(), swimSteer));
        return (float) Mth.clamp(-Math.toDegrees(Math.atan2(dy, horiz)), -40, 50);
    }

    /** A maximum of four distinct recovery attempts. Emergency air handling bypasses learning. */
    private void waterEscape() {
        if (!self.isInWater() || self.isPassenger() || self.isInLava() || self.getAbilities().flying || (moveDir == null && escapeTicks <= 0)) {
            if (!self.isInWater() && self.isAlive()) finishRecovery(true);
            else recoveryStart = null;
            wetAnchor = null; wetTicks = 0; escapeTicks = 0;
            return;
        }
        if (lowRecoveryAir()) {
            recoveryStart = null;
            if (escapeTicks > 0) escapeAction = 2;
        }
        if (escapeTicks > 0) {
            Vec3 b = escapeBase;
            moveDir = switch (escapeAction) {
                case 0 -> new Vec3(b.z, 0, -b.x);
                case 1 -> new Vec3(-b.z, 0, b.x);
                case 2 -> null;
                default -> new Vec3(-b.x, 0, -b.z);
            };
            if (escapeAction == 2) { jump = true; dive = false; }
            if (--escapeTicks == 0) {
                boolean success = finishRecovery(false);
                escapeStage++;
                if (!success && escapeStage < 4) beginRecovery();
                wetAnchor = self.position(); wetTicks = 0;
            }
            return;
        }
        if (wetAnchor == null) wetAnchor = self.position();
        if (++wetTicks < 20) return;
        boolean stuck = self.position().distanceTo(wetAnchor) < 0.3;
        wetAnchor = self.position(); wetTicks = 0;
        if (stuck) {
            Vec3 h = new Vec3(moveDir.x, 0, moveDir.z);
            escapeBase = h.lengthSqr() < 1e-4 ? new Vec3(1,0,0) : h.normalize();
            escapeStage = 0; escapeTried = 0;
            beginRecovery();
            waterEscapes++;
        }
    }

    private boolean comingUp;

    /** Low on air: up, and up there until the lungs are nearly full again (turning back at the same mark meant bobbing just under the surface). */
    private boolean comingUp() {
        double air = self.getAirSupply() / (double) self.getMaxAirSupply();
        double mark = comingUp ? 0.8 : Caution.airUp(self.level().getGameTime());
        if (air >= mark && air < 0.75) {
            BlockPos eye = BlockPos.containing(self.getEyePosition());
            int deep = 0;
            while (deep < 20 && water(eye.above(deep))) {
                deep++;
            }
            mark = Math.min(0.75, (deep * 12 + 30) / (double) self.getMaxAirSupply()); // (a block takes ten ticks and more)
        }
        comingUp = air < mark;
        return comingUp;
    }

    /** Water a body can swim through: not the leaves, roots, fences... that merely stand in water. */
    private boolean openWater(BlockPos p) {
        return water(p) && self.level().getBlockState(p).getCollisionShape(self.level(), p).isEmpty();
    }

    private boolean lowRecoveryAir() {
        return self.getAirSupply() < self.getMaxAirSupply() * Caution.airUp(self.level().getGameTime());
    }

    private void beginRecovery() {
        recoveryStart = null;
        if (lowRecoveryAir()) { escapeAction = 2; escapeTicks = 30; return; }
        int mask = 0;
        Vec3[] directions = {new Vec3(escapeBase.z,0,-escapeBase.x), new Vec3(-escapeBase.z,0,escapeBase.x),
                new Vec3(0,1,0), new Vec3(-escapeBase.x,0,-escapeBase.z)};
        for (int a=0;a<4;a++) {
            Vec3 step = directions[a].scale(0.6);
            BlockPos cell = BlockPos.containing(self.position().add(step));
            if ((escapeTried & (1 << a)) == 0 && !self.level().getFluidState(cell).is(net.minecraft.tags.FluidTags.LAVA)
                    && self.level().noCollision(self, self.getBoundingBox().move(step))) mask |= 1 << a;
        }
        recoveryState = (self.horizontalCollision ? 1 : 0) | (self.isUnderWater() ? 2 : 0)
                | (lastGoal != null && lastGoal.y > self.getY()+0.5 ? 4 : 0);
        recoveryBrain = recoveryBrain();
        escapeAction = recoveryBrain == null ? (mask == 0 ? -1 : Integer.numberOfTrailingZeros(mask))
                : recoveryBrain.chooseMethod(0,recoveryState,mask,recoveryRandom);
        if (escapeAction < 0) { escapeTicks = 0; return; }
        escapeTried |= 1 << escapeAction;
        escapeTicks = 30;
        if (recoveryBrain != null && lastGoal != null && self.level().getGameTime()-lastGoalTick <= 5) {
            recoveryStart = self.position(); recoveryGoal = lastGoal;
            recoveryHealth = self.getHealth(); recoveryAir = self.getAirSupply(); recoveryStarted = self.level().getGameTime();
        }
    }

    private boolean finishRecovery(boolean exited) {
        if (recoveryStart == null) return false;
        Vec3 start = recoveryStart; recoveryStart = null;
        if (recoveryBrain != recoveryBrain() || lastGoal == null || recoveryGoal.distanceToSqr(lastGoal)>4
                || lowRecoveryAir() || !self.isAlive() || self.level().getGameTime()-recoveryStarted<5
                || self.level().getGameTime()-lastGoalTick>5) return false;
        double moved = self.position().distanceTo(start);
        double progress = start.distanceTo(recoveryGoal)-self.position().distanceTo(recoveryGoal);
        float damage = Math.max(0,recoveryHealth-self.getHealth());
        boolean success = com.rlclones.ai.brain.RecoveryLearning.succeeded(moved,progress,damage,exited);
        float reward = com.rlclones.ai.brain.RecoveryLearning.reward(moved,progress,damage,recoveryAir-self.getAirSupply(),exited);
        recoveryBrain.recordMethod(0,recoveryState,escapeAction,reward,success);
        if(self instanceof com.rlclones.clone.ClonePlayer clone)DevelopmentLearning.publish(clone,0,recoveryState,escapeAction,reward,success);
        return success;
    }

    private int breathSteps;
    // Once an emergency pocket is found, stay there until the air reserve is restored.
    private boolean recoveringAirPocket;

    /** When it last dug into the roof for air. */
    private long roofAt = Long.MIN_VALUE;
    private boolean roofStand;
    private BlockPos roofDig;

    public int breathStepsTaken() {
        return breathSteps;
    }

    /**
     * Low on air with water all the way up to a ceiling, going straight up is useless: swim along the water to the nearest
     * air pocket (searched through water and air cells). False when the surface is right above, or no air is reachable.
     */
    private boolean breathSteer() {
        if (!self.isInWater() || self.isPassenger() || self.isInLava() || self.hasEffect(MobEffects.WATER_BREATHING) || self.canBreatheUnderwater()
                || self.getAbilities().flying) {
            recoveringAirPocket = false;
            return false;
        }
        if (self.getAirSupply() >= self.getMaxAirSupply() * (recoveringAirPocket ? 0.9 : 0.5)) {
            recoveringAirPocket = false;
            return false;
        }
        BlockPos head = BlockPos.containing(self.getEyePosition());
        if (!water(head)) {
            if (!recoveringAirPocket || !airCell(head)) return false;
            holdAirColumn(head);
            return true;
        }
        BlockPos up = head;
        while (openWater(up) && up.getY() < head.getY() + 40) {
            up = up.above();
        }
        if (airCell(up)) {
            if (!recoveringAirPocket && (!self.verticalCollision || self.onGround())) return false; // ordinary surface swimming is unchanged
            holdAirColumn(up);
            return true;
        }
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        java.util.HashMap<BlockPos, BlockPos> from = new java.util.HashMap<>();
        queue.add(head);
        from.put(head, head);
        BlockPos found = null;
        BlockPos roof = null;
        while (!queue.isEmpty() && from.size() < 2500 && found == null) {
            BlockPos cur = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = cur.relative(d);
                if (from.containsKey(n) || Math.abs(n.getX() - head.getX()) + Math.abs(n.getZ() - head.getZ()) > 16 || Math.abs(n.getY() - head.getY()) > 12) {
                    continue;
                }
                if (airCell(n)) {
                    from.put(n, cur);
                    found = n;
                    break;
                }
                if (openWater(n)) {
                    from.put(n, cur);
                    int bed = self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, n.getX(), n.getZ());
                    if (n.getY() >= bed && (n.distManhattan(head) + self.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, n.getX(), n.getZ()) - n.getY()) * 8 < self.getAirSupply() + self.getHealth() * 10) {
                        found = n; // nothing but water from there to the open: that way, not through the rock (soak: drowned digging at the ceiling, 24 under the sea and two steps from it)
                        break;
                    }
                    queue.add(n);
                } else if (d == Direction.UP && roof == null && roofOnly(n)) {
                    roof = n;
                }
            }
        }
        if (found == null) {
            if (airCell(up.above()) || openWater(up.above())) {
                mine(up); // shut in under one layer (leaves, ice): through it
                return false;
            }
            if (roofDig != null && from.containsKey(roofDig.below()) && !from.containsKey(roofDig) && roofOnly(roofDig)) {
                roof = roofDig; // (the one begun)
            }
            roofDig = roof;
            if (roof == null || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)) {
                return false;
            }
            found = roof.below();
            Vec3 off = Vec3.atCenterOf(roof).subtract(self.position()).multiply(1, 0, 1);
            if (off.length() < 1.2) {
                up = roof;
                // solid rock: water does not rise into a hole in the roof. From the ground, if the roof can be reached from there: afloat it takes five times as long
                prepareAirRecovery();
                moveDir = off.length() > 0.2 ? off.scale(Math.min(3.0, 1.0 / off.length())) : null; // (digging all the while: "there" and "not quite there" took turns in the current)
                BlockPos floor = self.blockPosition();
                while (openWater(floor.below()) && up.getY() - floor.getY() < 6) {
                    floor = floor.below();
                }
                boolean stand = up.getY() - floor.getY() < 6;
                roofStand = stand;
                if (stand && !self.onGround()) {
                    self.setDeltaMovement(self.getDeltaMovement().add(0, -0.04, 0));
                }
                Equipment.select(self, Equipment.bestToolSlot(self, self.level().getBlockState(up)));
                roofAt = Long.MIN_VALUE;
                mine(up);
                roofAt = self.level().getGameTime(); // (nothing else is dug meanwhile: the two took turns, and neither got anywhere)
                return true;
            }
        }
        BlockPos step = found;
        BlockPos aside = null; // (the first one that is not straight above or below us)
        for (BlockPos p = found; !p.equals(head); p = from.get(p)) {
            step = p;
            aside = p.getX() != head.getX() || p.getZ() != head.getZ() ? p : aside;
        }
        recoveringAirPocket = true;
        prepareAirRecovery();
        Vec3 to = Vec3.atCenterOf(step).subtract(self.getEyePosition()); // (the way is one for the head: with the middle of the body led along it, the head hung on a cell above)
        boolean lie = step.getY() < head.getY() && step.getY() >= self.getBlockY() && aside != null && !self.isVisuallySwimming(); // (the way out is at the height of our feet: lying flat, or it stood there until it was drowned)
        Vec3 flat = lie ? Vec3.atCenterOf(aside).subtract(self.position()).multiply(1, 0, 1) : new Vec3(to.x, 0, to.z);
        moveDir = flat.lengthSqr() > 0.01 ? flat.scale(Math.min(3.0, 1.0 / flat.length())) : null; // (right under a hole one block wide: 0.2 off the middle does not fit)
        if (to.y > 0.3) {
            jump = true;
            self.setDeltaMovement(self.getDeltaMovement().add(0, 0.04, 0));
        } else if (to.y < -0.3) {
            dive = diveHard = true; // (with the jump key held, as it is when the air runs out, it hung there)
        } else if (self.isVisuallySwimming()) {
            self.setDeltaMovement(self.getDeltaMovement().add(0, to.y * 0.1, 0)); // (four hundredths too low it lay before a gap, held by the step under it)
        }
        if (lie || step.getY() == head.getY() && !openWater(step.below())) {
            sprint = true; // a gap only one block high: swimming lies flat, standing does not fit
        }
        breathSteps++;
        return true;
    }

    /** Rock that stays where it is, with no water or lava beside it to run into the hole. */
    private boolean roofOnly(BlockPos p) {
        if (self.level().getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.FallingBlock || self.level().getBlockState(p.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock) {
            return false;
        }
        for (Direction d : Direction.values()) {
            if (d != Direction.DOWN && !self.level().getFluidState(p.relative(d)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private void prepareAirRecovery() {
        // Ignore stale goal input and sprint-swimming while seeking or holding air.
        forward = 0; strafe = 0; sprint = false; sneak = false;
        dive = false; diveHard = false; swimSteer = null; swimGoal = null;
        sweep = false;
    }

    private void holdAirColumn(BlockPos air) {
        prepareAirRecovery();
        Vec3 center = Vec3.atCenterOf(air);
        Vec3 flat = new Vec3(center.x - self.getX(), 0, center.z - self.getZ());
        // Slow down within the column so momentum does not carry us back underwater.
        moveDir = flat.lengthSqr() > 0.01 /* (0.2 off, a body flat in the water still hung under the lip of the bank by a hair: drowned there) */ ? flat.scale(Math.min(3.0, 1.0 / flat.length())) : null;
        Vec3 velocity = self.getDeltaMovement();
        self.setDeltaMovement(velocity.x * 0.5, Math.max(0, velocity.y), velocity.z * 0.5);
        jump = true;
        breathSteps++;
    }

    /** Open air we can breathe in: no solid block, no fluid. */
    private boolean airCell(BlockPos p) {
        var st = self.level().getBlockState(p);
        return st.getFluidState().isEmpty() && st.getCollisionShape(self.level(), p).isEmpty();
    }

    /**
     * On a ladder and the goal is higher up: face the wall the ladder hangs on and press into it (that is what climbs). With the goal straight above
     * there is no sideways part to steer by, and clones stood on the ladder facing the other way, going nowhere.
     */
    private void ladderAssist() {
        if (!self.onClimbable() || lastGoal == null || self.level().getGameTime() - lastGoalTick > 5 || sneak) {
            return;
        }
        BlockPos cell = self.blockPosition();
        net.minecraft.world.level.block.state.BlockState st = self.level().getBlockState(cell);
        if (!(st.getBlock() instanceof net.minecraft.world.level.block.LadderBlock)) {
            return;
        }
        net.minecraft.core.Direction wall = st.getValue(net.minecraft.world.level.block.LadderBlock.FACING).getOpposite(); // the ladder hangs on the wall behind it
        if (lastGoal.y > self.getY() + 0.7) {
            lookAt(Vec3.atCenterOf(cell.relative(wall)));
            moveDir = null;
            forward = 1f;
            jump = true;
            ladderClimbs++;
        }
    }

    /** Ticks spent climbing a ladder with the assist (tests). */
    public int ladderClimbs;
    /** Ticks a ridden horse was driven by hand (tests, soak). */
    public int ridden;

    public void tick() {
        // Motor.tick may precede this tick's mine() call. Retain the previous tick's
        // progress for one tick, matching miningCommitted() and the active claim lease.
        long mineNow = self.level().getGameTime();
        if(breakingPos!=null && (lastMineCall>mineNow || lastMineCall<mineNow-1 || !self.isAlive() || self.isRemoved() || breakingLevel!=self.level()
                || BlockClaims.takenByOther(self.level(),breakingPos,self.getUUID(),mineNow)))resetMining();
        keepIntent();
        if (self.onGround() || self.isInWater() || self.onClimbable() || mineNow - hopAt > 12) {
            hopDir = null;
        } else if (hopDir != null && moveDir == null && forward == 0 && strafe == 0) {
            moveDir = hopDir; // (many a mind walks only while its feet are on the ground: without a push in the air the hop came down where it began)
            trackProgress(true);
        }
        boating.tick();
        ladderAssist();
        flight();
        waterEscape();
        if (breathSteer()) recoveryStart = null; // emergency steering must not be credited to the learned action.
        sweepAhead();
        boolean stroke = swimStroke();
        // rotation
        float yaw = self.getYRot();
        float pitch = self.getXRot();
        float targetYaw = yaw;
        float targetPitch = pitch;
        if (lookTarget != null) {
            Vec3 eye = self.getEyePosition();
            double dx = lookTarget.x - eye.x;
            double dy = lookTarget.y - eye.y;
            double dz = lookTarget.z - eye.z;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            targetYaw = (float) Math.toDegrees(Mth.atan2(dz, dx)) - 90.0F;
            targetPitch = (float) -Math.toDegrees(Mth.atan2(dy, horiz));
        } else if (hasAngles) {
            targetYaw = wantYaw;
            targetPitch = wantPitch;
        } else if (moveDir != null) {
            targetYaw = (float) Math.toDegrees(Mth.atan2(moveDir.z, moveDir.x)) - 90.0F;
            targetPitch = stroke ? swimPitch() : self.level().dimension() == net.minecraft.world.level.Level.OVERWORLD ? 0f : 12f; // (level, the look meets the eyes of every enderman more than eighteen blocks off: soak, all of those that came after us in the End)
        }
        float dyaw = Mth.clamp(Mth.wrapDegrees(targetYaw - yaw), -MAX_YAW_STEP, MAX_YAW_STEP);
        float dpitch = Mth.clamp(targetPitch - pitch, -MAX_PITCH_STEP, MAX_PITCH_STEP);
        float newYaw = Mth.wrapDegrees(yaw + dyaw);
        float newPitch = Mth.clamp(pitch + dpitch, -90f, 90f);
        self.setYRot(newYaw);
        self.setYHeadRot(newYaw);
        self.setXRot(newPitch);

        boolean wades = self.isInWater() && breakingPos != null && self.level().getGameTime() - lastMineCall <= 1 && wading();
        if (wades && mineStand != null && moveDir == null && forward == 0 && strafe == 0 && horizontalDistance(self.position(), mineStand) > 0.15) {
            moveToward(mineStand); // the stream carries us off: against it
        }
        // movement relative to the new facing
        float zza = forward;
        float xxa = strafe;
        if (moveDir != null) {
            double rad = Math.toRadians(newYaw);
            double fx = -Math.sin(rad);
            double fz = Math.cos(rad);
            double lx = Math.cos(rad);
            double lz = Math.sin(rad);
            zza = (float) (moveDir.x * fx + moveDir.z * fz);
            xxa = (float) (moveDir.x * lx + moveDir.z * lz);
        }
        float len = Mth.sqrt(zza * zza + xxa * xxa);
        if (len > 1f) {
            zza /= len;
            xxa /= len;
        }
        boolean using = self.isUsingItem() && !self.isPassenger();
        if (using) {
            zza *= 0.2f;
            xxa *= 0.2f;
        }
        if (!daring && !self.isInLava() && (Math.abs(zza) > 0.05f || Math.abs(xxa) > 0.05f) && hazardAhead(newYaw, zza, xxa)) {
            zza = 0f; // lava or fire in the next step: not that way (the path planner steers round; this is for the straight walks)
            xxa = 0f;
            hazardBrakes++;
        }
        if (!sneak && !daring && self.onGround() && !self.isInWater() && (Math.abs(zza) > 0.05f || Math.abs(xxa) > 0.05f)
                && deadlyDropAhead(newYaw, zza, xxa, 0.9)) {
            // a deadly drop right in front: crouch like a careful player, so the feet cannot slip over the edge
            sneak = true;
            edgeSneaks++;
            atEdgeTicks = 30;
        } else if (!sneak && !daring && self.onGround() && !self.isPassenger() && Math.abs(zza) <= 0.05f && Math.abs(xxa) <= 0.05f
                && (self.getDeltaMovement().x != 0 || self.getDeltaMovement().z != 0) && dropAt(self.getX(), self.getZ()) >= 4 + (self.getHealth() > 10 ? 1 : 0)) {
            sneak = true; // stopped with the toes over the edge: getting up at once, what is left of the swing carried us over it
        }
        if (!daring && !self.onGround() && !self.isInWater() && !self.isInLava() && !self.onClimbable() && !self.isPassenger() && !self.isFallFlying()
                && !self.getAbilities().flying && (Math.abs(zza) > 0.05f || Math.abs(xxa) > 0.05f) && drifting(newYaw, zza, xxa)) {
            // in the air crouching holds nobody: no steering over the edge the hop began beside, and against the swing that still carries us there
            Vec3 v = self.getDeltaMovement();
            double rad = Math.toRadians(newYaw);
            float back = v.x * (Math.cos(rad) * xxa - Math.sin(rad) * zza) + v.z * (Math.cos(rad) * zza + Math.sin(rad) * xxa) > 0 ? -1f : 0f;
            zza *= back;
            xxa *= back;
        }
        atEdge = atEdgeTicks > 0;
        if (atEdgeTicks > 0) {
            atEdgeTicks--;
        }
        if (sneak) {
            zza *= 0.3f;
            xxa *= 0.3f;
        }
        if (stroke) {
            sprint = true; // swimming is sprinting in water
        } else if (sprint && !recoveringAirPocket && self.isUnderWater() && comingUp()) {
            sprint = false; // (lying flat it goes where it looks, the jump key or not: soak, drowned with its eyes on a fish)
        }
        boolean canSprint = sprint && zza >= 0.8f && !using && !sneak && !self.hasEffect(MobEffects.BLINDNESS)
                && (self.getFoodData().getFoodLevel() > 6 || self.getAbilities().mayfly)
                && (self.getFoodData().getFoodLevel() > 14 || FoodAid.foodItems(self) > 0 || self.getAbilities().mayfly || self.isInWater() || self.getHealth() < 8f);
        // (sprinting burns a food point every 40 blocks, walking none: with nothing to eat and the gauge below 14 the clone walks, unless it swims or is hurt and running away)
        if (self.isSprinting() != canSprint) {
            self.setSprinting(canSprint);
        }
        if (self.isShiftKeyDown() != sneak) {
            self.setShiftKeyDown(sneak);
        }
        boolean moving = Math.abs(zza) > 0.05f || Math.abs(xxa) > 0.05f;
        if (moving && self.horizontalCollision && self.onGround() && !noHop) {
            openDoorAhead();
            if (daring || !deadlyDropAhead(newYaw, zza, xxa, self.isSprinting() ? 4.6 : 1.3)) { // (as far as a hop carries)
                // (brushing along a wall at a deadly edge: in the air crouching holds nobody back)
                jump = true;
            }
        }
        if (self.isInLava() && !daring) { // (whoever dares sees to it himself: in a fall of lava this swims up it for good)
            jump = true;
        } else if (self.isInWater()) {
            if (stroke) {
                jump = false; // the stroke carries us (the body follows the look)
                if (!self.isSwimming() && !self.isUnderWater()) {
                    // head still above the surface: duck under first (swimming starts with the eyes in the water)
                    self.setDeltaMovement(self.getDeltaMovement().add(0, -0.04, 0));
                }
                swimStrokes++;
                if (self.isSwimming()) {
                    swimPoseTicks++;
                }
                // no headway for two seconds (snagged on something): swim the plain way for a while
                if (strokeFrom == null || ++strokeTicks >= 40) {
                    if (strokeFrom != null && horizontalDistance(strokeFrom, self.position()) < 1.0) {
                        swimStalls++;
                        strokeOffUntil = self.level().getGameTime() + 80;
                    }
                    strokeFrom = self.position();
                    strokeTicks = 0;
                }
            } else if (roofStand && roofAt == self.level().getGameTime()) {
                jump = false; // (on its feet: afloat it takes five times as long)
            } else if (dive && (diveHard || !comingUp())) {
                // sink on purpose (what holding the sneak key does for a player in water)
                jump = false;
                self.setDeltaMovement(self.getDeltaMovement().add(0, -0.04, 0));
                dives++;
            } else if (!wades) {
                // swim: keep the head above the surface; with forward input this also climbs out onto a ledge
                jump = true;
            }
        }
        if (flyGoal != null && self.getAbilities().flying) {
            Vec3 dm = self.getDeltaMovement();
            double dy = flyGoal.y - self.getY();
            double vy = Mth.clamp(dy * 0.35, -0.6, 0.6);
            if (self.horizontalCollision && !(self instanceof com.rlclones.clone.ClonePlayer cp && cp.phasing)) {
                vy = Math.max(vy, 0.5); // a wall in the way: up and over
            }
            self.setDeltaMovement(dm.x, vy, dm.z);
            if (horizontalDistance(self.position(), flyGoal) < 0.6) {
                self.setDeltaMovement(dm.x * 0.5, self.getDeltaMovement().y, dm.z * 0.5); // hover there
            }
            jump = false;
            creativeFlightTicks++;
        }
        self.zza = zza;
        self.xxa = xxa;
        if (self.getAirSupply() >= self.getMaxAirSupply() / 2) {
            airLog.setLength(0);
        } else if (self.getAirSupply() % 10 == 0 && airLog.length() < 1500) {
            airLog.append(String.format(java.util.Locale.ROOT, "[%d %.1f,%.1f,%.1f v%.2f %s%s%s%s%s]", self.getAirSupply(), self.getX(), self.getY(), self.getZ(), self.getDeltaMovement().y,
                    jump ? "J" : "", stroke ? "S" : "", self.isSwimming() ? "s" : "", recoveringAirPocket ? "P" : "", moveDir == null ? "" : String.format(java.util.Locale.ROOT, " %.1f,%.1f", moveDir.x, moveDir.z)));
        }
        if(jump && self.onGround() && !self.isInWater() && !self.isInLava() && !self.onClimbable() && !PillarSpace.clear(self,0.6))jump=false;
        self.setJumping(jump);
        if (jump && self.onGround() && moveDir != null && (self.horizontalCollision || walks)) {
            hopDir = moveDir;
            hopAt = mineNow;
        }
        if (self.isPassenger() && self.getVehicle() instanceof net.minecraft.world.entity.animal.horse.AbstractHorse steed && steed.isAlive() && steed.isSaddled()
                && steed.getControllingPassenger() == self && !self.level().isClientSide) {
            // a rider on a saddled horse is steered by the client that rides it (it sends the horse's moves); a clone has no client, so the horse is told here to take
            // a step the way its rider's inputs say (the horse reads zza / xxa and the yaw off its rider)
            steed.travel(Vec3.ZERO);
            ridden++;
        }

        // reset one-tick intentions
        lookTarget = null;
        hasAngles = false;
        moveDir = null;
        forward = 0;
        strafe = 0;
        jump = false;
        sprint = false;
        sneak = false;
        dive = false;
        diveHard = false;
        sweep = false;
        flyGoal = null;
        swimSteer = null;
        swimGoal = null;
        noHop = false;
        daring = false;
        if (!moving) {
            progressAnchor = null;
        }
    }
}
