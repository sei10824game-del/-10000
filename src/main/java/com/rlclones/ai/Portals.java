package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.clone.Bases;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The way to the Nether. With a pickaxe that can take obsidian and a water bucket, the clone pours water onto lava
 * sources and mines the obsidian; with ten of it (plus four corner blocks) and flint and steel it builds and lights a
 * portal and tells the others where it is (like a base). A clone that has never been to the Nether walks in, has a look
 * around near the portal and comes back when it likes; and anybody running from monsters jumps into a nearby portal.
 */
public final class Portals {
    public enum Status {WORKING, DONE, FAILED}

    private enum Job {OBSIDIAN, BUILD, VISIT}

    private final ClonePlayer self;
    private final Motor motor;

    private Job job;
    private int ticks;
    private int stage;
    private BlockPos lava;
    private BlockPos waterAt;
    private BlockPos obsidianAt;
    private BlockPos origin;
    private final List<BlockPos> plan = new ArrayList<>();
    private int tries;

    // travelling through
    @Nullable
    private BlockPos arrivedAt;
    private boolean steppingOut;
    private long stayUntil = Long.MIN_VALUE;
    private boolean returning;
    private int stuckOut;
    @Nullable
    private BlockPos homePortal;

    public int obsidianMade;
    public int portalsBuilt;
    public int netherTrips;
    public int homeTrips;
    public int portalEscapes;
    private boolean inPortal;
    public String debug = "";
    private String note = "";

    public Portals(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    public static final String NETHER_FLAG = "visited:minecraft:the_nether";

    private ServerLevel level() {
        return self.serverLevel();
    }

    private int count(net.minecraft.world.item.Item item) {
        return self.getInventory().countItem(item);
    }

    private int slotOf(net.minecraft.world.item.Item item) {
        Inventory inv = self.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    private boolean canMineObsidian() {
        return Equipment.canHarvest(self, Blocks.OBSIDIAN.defaultBlockState());
    }

    private boolean isPortal(BlockPos p) {
        return level().getBlockState(p).is(Blocks.NETHER_PORTAL);
    }

    /** A known portal of this dimension that still stands (gone ones are forgotten). */
    @Nullable
    public BlockPos knownPortal(double radius) {
        Bases bases = Bases.get(self.getServer());
        Bases.Portal p = bases.nearestPortal(level().dimension(), self.position(), radius);
        while (p != null && !isPortal(p.pos())) {
            bases.forgetPortal(p);
            p = bases.nearestPortal(level().dimension(), self.position(), radius);
        }
        return p == null ? null : p.pos();
    }

    private boolean visited() {
        return self.getCloneBrain() != null && self.getCloneBrain().hasFlag(NETHER_FLAG);
    }

    // ================================================================== what is there to do

    @Nullable
    private BlockPos lavaSource() {
        BlockPos feet = self.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-12, -3, -12), feet.offset(12, 2, 12))) {
            if (!level().getFluidState(p).is(FluidTags.LAVA) || !level().getFluidState(p).isSource()) {
                continue;
            }
            if (waterSpot(p) == null) {
                continue;
            }
            double d = p.distSqr(feet) + (standsBy(p, waterSpot(p)) ? 0 : 400);
            if (d < bestD) {
                bestD = d;
                best = p.immutable();
            }
        }
        return best;
    }

    /** Where to pour the water so that it reaches the lava source: a free spot beside it with ground under it. */
    @Nullable
    private BlockPos waterSpot(BlockPos lava) {
        BlockPos any = null;
        for (int up = 0; up <= 1 && !skipped.contains(lava.asLong()) && (up == 0 || level().getBlockState(lava.above()).canBeReplaced()) /* (a block on it: the water never got there, and was poured for 50000 ticks) */; up++) {
            // beside it, or (a pool in the ground) on the ground next to it: the water flows over the source
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos w = lava.relative(d).above(up);
                if (level().getBlockState(w).isAir() && level().getBlockState(w.below()).isFaceSturdy(level(), w.below(), Direction.UP)) {
                    if (standsBy(lava, w)) {
                        return w.immutable();
                    }
                    any = any == null ? w.immutable() : any;
                }
            }
        }
        return any;
    }

    /** Is there room to stand behind the water (away from the lava)? */
    private boolean standsBy(BlockPos lava, BlockPos water) {
        BlockPos s = water.offset(water.getX() - lava.getX(), 0, water.getZ() - lava.getZ());
        return level().getBlockState(s).isAir() && level().getBlockState(s.above()).isAir() && level().getBlockState(s.below()).isFaceSturdy(level(), s.below(), Direction.UP);
    }

    private boolean wantsObsidian() {
        return count(Items.OBSIDIAN) < 10 && canMineObsidian() && count(Items.WATER_BUCKET) > 0 && knownPortal(128) == null
                && level().dimension() == Level.OVERWORLD && com.rlclones.Config.get(com.rlclones.Config.ALLOW_BLOCK_BREAKING, true);
    }

    private int cornerBlocks() {
        int n = 0;
        for (ItemStack s : self.getInventory().items) {
            if (Equipment.isBuildingBlock(self, s) && !s.is(Items.OBSIDIAN)) {
                n += s.getCount();
            }
        }
        return n;
    }

    boolean canBuild() {
        int have = count(Items.OBSIDIAN) + begun();
        return count(Items.FLINT_AND_STEEL) > 0 && knownPortal(128) == null && com.rlclones.Config.get(com.rlclones.Config.ALLOW_BLOCK_PLACING, true)
                && (have >= 14 || have >= 10 && cornerBlocks() >= 4);
    }

    /** Obsidian standing in the frame we began. */
    int begun() {
        int n = 0;
        if (origin != null && level().dimension() == Level.OVERWORLD && origin.closerThan(self.blockPosition(), 48)) {
            for (BlockPos p : plan) {
                n += level().getBlockState(p).is(Blocks.OBSIDIAN) ? 1 : 0;
            }
        }
        return n;
    }

    /** The water we poured and did not get back; null when there is none. */
    @Nullable
    BlockPos waterLeft() {
        return waterAt != null && level().dimension() == Level.OVERWORLD && level().isLoaded(waterAt) && waterAt.closerThan(self.blockPosition(), 48)
                && level().getFluidState(waterAt).is(FluidTags.WATER) && level().getFluidState(waterAt).isSource() ? waterAt : null;
    }

    /** The frame begun, to go back to; null when none is. */
    @Nullable
    BlockPos frame() {
        return begun() > 0 ? origin : null;
    }

    private boolean wantsVisit() {
        return !visited() && level().dimension() == Level.OVERWORLD && knownPortal(64) != null;
    }

    public boolean hasWork() {
        if (busy()) {
            return false;
        }
        return canBuild() || wantsVisit() || wantsObsidian() && lavaSource() != null;
    }

    public void begin() {
        clearing = 0;
        ticks = 0;
        stage = 0;
        tries = 0;
        job = canBuild() ? Job.BUILD : wantsVisit() ? Job.VISIT : wantsObsidian() ? Job.OBSIDIAN : null;
        motor.resetStuck();
    }

    /** Back at the water we left: into the bucket with it. */
    void scoop() {
        begin();
        job = Job.OBSIDIAN;
        stage = 5;
    }

    public Status tick() {
        if (job == null || ++ticks > 3000) {
            return Status.DONE;
        }
        debug = job + " stage=" + stage + " t=" + ticks + " " + note;
        return switch (job) {
            case OBSIDIAN -> obsidianTick();
            case BUILD -> buildTick();
            case VISIT -> visitTick();
        };
    }

    // ================================================================== obsidian

    private void aimAt(Vec3 p) {
        Vec3 eye = self.getEyePosition();
        float yaw = (float) Math.toDegrees(Mth.atan2(p.z - eye.z, p.x - eye.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Mth.atan2(p.y - eye.y, Math.sqrt((p.x - eye.x) * (p.x - eye.x) + (p.z - eye.z) * (p.z - eye.z))));
        motor.lookAngles(yaw, pitch);
    }

    private boolean aimed(Vec3 p) {
        Vec3 eye = self.getEyePosition();
        float yaw = (float) Math.toDegrees(Mth.atan2(p.z - eye.z, p.x - eye.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Mth.atan2(p.y - eye.y, Math.sqrt((p.x - eye.x) * (p.x - eye.x) + (p.z - eye.z) * (p.z - eye.z))));
        return Math.abs(Mth.wrapDegrees(self.getYRot() - yaw)) < 2f && Math.abs(self.getXRot() - pitch) < 2f;
    }

    private Status obsidianTick() {
        switch (stage) {
            case 0 -> {
                if (!wantsObsidian()) {
                    return Status.DONE;
                }
                lava = lavaSource();
                waterAt = lava == null ? null : waterSpot(lava);
                if (lava == null || waterAt == null) {
                    return Status.DONE;
                }
                stage = 1;
            }
            case 1 -> {
                note = "pour at " + waterAt.toShortString() + " lava " + lava.toShortString() + " tries " + tries;
                // close enough to pour, but not standing next to the lava
                Vec3 pour = new Vec3(waterAt.getX() + 0.5, waterAt.getY(), waterAt.getZ() + 0.5);
                double d = self.getEyePosition().distanceTo(pour);
                if (d > 3.8 || Motor.horizontalDistance(self.position(), Vec3.atCenterOf(lava)) < 1.3) {
                    Vec3 away = new Vec3(waterAt.getX() - lava.getX(), 0, waterAt.getZ() - lava.getZ()).normalize();
                    Vec3 stand = Vec3.atBottomCenterOf(waterAt).add(away.scale(1.5));
                    motor.navigate(stand, 0.6, false);
                    if (Motor.horizontalDistance(self.position(), stand) < 1.2) {
                        motor.moveToward(stand);
                    }
                    return motor.stuckCount() > 6 ? Status.FAILED : Status.WORKING;
                }
                motor.stop();
                aimAt(pour);
                if (aimed(pour)) {
                    Equipment.select(self, slotOf(Items.WATER_BUCKET));
                    if (self.getMainHandItem().is(Items.WATER_BUCKET) && motor.useHeldItem(InteractionHand.MAIN_HAND)) {
                        stage = 2;
                        tries = 0;
                        madeBefore = obsidianMade;
                    }
                }
                if (++tries > 60) {
                    return Status.FAILED;
                }
            }
            case 2 -> {
                // the water needs a moment to run over the lava; all it reaches turns to obsidian
                motor.stop();
                note = "poured: lava now " + level().getBlockState(lava) + " water " + level().getFluidState(waterAt).isSource();
                if (++tries > 40 || level().getBlockState(lava).is(Blocks.OBSIDIAN) && tries > 25) {
                    stage = 3;
                    tries = 0;
                }
            }
            case 3 -> {
                // dug with the water left where it is: what falls floats, and there is no lava under the next one
                if (obsidianAt != null && !level().getBlockState(obsidianAt).is(Blocks.OBSIDIAN)) {
                    obsidianMade++;
                    stage = 4;
                    tries = 0;
                    return Status.WORKING;
                }
                if (obsidianAt == null) {
                    obsidianAt = count(Items.OBSIDIAN) >= 10 ? null : obsidianNear();
                    if (obsidianAt == null && count(Items.OBSIDIAN) < 10 && lava != null && level().getBlockState(lava).is(Blocks.OBSIDIAN) && !skipped.contains(lava.asLong())) {
                        obsidianAt = lava; // (poured from further off than a pickaxe reaches)
                    }
                    tries = 0;
                    if (obsidianAt == null) {
                        if (lava != null && obsidianMade == madeBefore) {
                            skipped.add(lava.asLong()); // (nothing came of it: another one next time)
                        }
                        stage = 5;
                        return Status.WORKING;
                    }
                }
                note = "digs the obsidian at " + obsidianAt.toShortString();
                if (++tries > 600) {
                    skipped.add(obsidianAt.asLong());
                    obsidianAt = null;
                    return Status.WORKING;
                }
                if (self.getEyePosition().distanceTo(Vec3.atCenterOf(obsidianAt)) > Motor.BLOCK_REACH - 0.5) {
                    motor.navigate(motor.approachPoint(obsidianAt), 1.5, false);
                    if (motor.stuckCount() > 6) {
                        tries = 600; // no way there: another one, or the water back
                    }
                    return Status.WORKING;
                }
                motor.stop();
                BlockPos ob = motor.obstruction(obsidianAt);
                if (ob != null) {
                    var st = level().getBlockState(ob);
                    float hard = st.getDestroySpeed(level(), ob);
                    if (hard >= 0 && hard < 50 && !st.hasBlockEntity()) {
                        Equipment.select(self, Equipment.bestToolSlot(self, st));
                        motor.mine(ob); // something fell in the way: clear it first
                        return Status.WORKING;
                    }
                }
                Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(obsidianAt)));
                motor.mine(obsidianAt);
            }
            case 4 -> {
                // walk over the dropped block (wherever it popped out to)
                var drops = drops();
                if (++tries > 100 || drops.isEmpty() && tries > 10) {
                    obsidianAt = null;
                    stage = 3;
                    return Status.WORKING;
                }
                if (drops.isEmpty()) {
                    return Status.WORKING;
                }
                Vec3 to = drops.get(0).position();
                if (drops.get(0).getY() < self.getY() - 0.4) {
                    to = Vec3.atBottomCenterOf(drops.get(0).blockPosition()); // down in the hole it left: into the middle of it, or we stand on the rim
                }
                motor.navigate(to, 0.3, false);
                if (Motor.horizontalDistance(self.position(), to) < 1.5) {
                    motor.moveToward(to);
                }
            }
            case 5 -> {
                // the water back into the bucket
                boolean again = count(Items.OBSIDIAN) < 10;
                if (waterAt == null || !level().getFluidState(waterAt).is(FluidTags.WATER) || !level().getFluidState(waterAt).isSource() || slotOf(Items.BUCKET) < 0 || ++tries > 200) {
                    tries = 0;
                    if (!combed && again && !drops().isEmpty()) {
                        combed = true; // (the water had carried it off: now it lies still)
                        stage = 4;
                        return Status.WORKING;
                    }
                    combed = false;
                    stage = 0;
                    return again && lavaSource() != null ? Status.WORKING : Status.DONE;
                }
                note = "scoops the water up at " + waterAt.toShortString();
                Vec3 water = Vec3.atBottomCenterOf(waterAt).add(0, 0.6, 0);
                double near = Math.max(1.9, 3.8 - tries * 0.03); // (down in a hole it is not to be had over the rim)
                if (self.getEyePosition().distanceTo(water) > near) {
                    motor.navigate(water, Math.min(1.5, near - 1), false);
                    return Status.WORKING;
                }
                motor.stop();
                aimAt(water);
                if (aimed(water)) {
                    Equipment.select(self, slotOf(Items.BUCKET));
                    motor.useHeldItem(InteractionHand.MAIN_HAND);
                }
            }
            default -> {
                return Status.DONE;
            }
        }
        return Status.WORKING;
    }

    /** Obsidian within reach, not the one we stand on. */
    @Nullable
    private BlockPos obsidianNear() {
        BlockPos feet = self.blockPosition();
        Vec3 eye = self.getEyePosition();
        BlockPos best = null;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-4, -2, -4), feet.offset(4, 3, 4))) {
            double d = Vec3.atCenterOf(p).distanceTo(eye);
            if (d < Motor.BLOCK_REACH - 0.5 && level().getBlockState(p).is(Blocks.OBSIDIAN) && !p.equals(feet.below()) && !skipped.contains(p.asLong())
                    && (best == null || d < Vec3.atCenterOf(best).distanceTo(eye))) {
                best = p.immutable();
            }
        }
        return best;
    }

    private boolean combed;

    private java.util.List<net.minecraft.world.entity.item.ItemEntity> drops() {
        return level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, self.getBoundingBox().inflate(8),
                e -> e.getItem().is(Items.OBSIDIAN) && !level().getFluidState(e.blockPosition().below()).is(FluidTags.LAVA) && !level().getFluidState(e.blockPosition()).is(FluidTags.LAVA));
    }

    private final java.util.Set<Long> skipped = new java.util.HashSet<>();
    private int madeBefore;

    /** Where to stand to pour the water: two steps from the lava with the water between; null when there is none about. */
    @Nullable
    BlockPos pourStand() {
        BlockPos l = wantsObsidian() ? lavaSource() : null;
        BlockPos w = l == null ? null : waterSpot(l);
        return w == null ? null : w.offset(w.getX() - l.getX(), 0, w.getZ() - l.getZ());
    }

    // ================================================================== building

    /** A spot for a 4 x 5 frame (opening 2 x 3) with room to stand in front: the one with the least in the way. */
    @Nullable
    private BlockPos findSite() {
        BlockPos feet = self.blockPosition();
        BlockPos best = null;
        int least = 25; // (more than that is a cave to be dug)
        for (int r = 2; r <= 8 && least > 0; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = -1; dy <= 1 && Math.max(Math.abs(dx), Math.abs(dz)) == r; dy++) {
                        BlockPos o = feet.offset(dx, dy, dz);
                        int cost = siteCost(o, least);
                        if (cost < least) {
                            least = cost;
                            best = o;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** What has to be cleared for a frame there, {@code most} when it is no place for one (or no better than that). */
    private int siteCost(BlockPos o, int most) {
        int cost = 0;
        for (int x = 0; x < 4; x++) {
            if (!level().getBlockState(o.offset(x, -1, 0)).isFaceSturdy(level(), o.offset(x, -1, 0), Direction.UP)
                    || (x == 1 || x == 2) && !level().getBlockState(o.offset(x, -1, -2)).isFaceSturdy(level(), o.offset(x, -1, -2), Direction.UP)) {
                return most; // (in front we stand; two steps further down the top is out of reach)
            }
        }
        for (BlockPos p : room(o)) {
            BlockState b = level().getBlockState(p);
            if (!b.isAir()) {
                if (p.getZ() == o.getZ() - 2 && !b.getCollisionShape(level(), p).isEmpty() || !b.getFluidState().isEmpty() || b.hasBlockEntity() || b.getDestroySpeed(level(), p) < 0 || b.getDestroySpeed(level(), p) > 5 || !Config.get(Config.ALLOW_BLOCK_BREAKING, true)
                        || (cost += b.getCollisionShape(level(), p).isEmpty() ? 0 : 1) >= most) {
                    return most;
                }
            }
        }
        return Bases.get(self.getServer()).nearest(level().dimension(), Vec3.atCenterOf(o), 6) == null ? cost : most;
    }

    /** The cells of the frame, its opening, and what we stand in and look through to build it; from the front to the back, from the top down. */
    private static List<BlockPos> room(BlockPos o) {
        List<BlockPos> out = new ArrayList<>();
        for (int z = -2; z <= 0; z++) {
            for (int y = z == -2 ? 2 : 4; y >= 0; y--) {
                for (int x = 0; x < 4; x++) {
                    if (z == 0 || y < 2 || x == 1 || x == 2) {
                        out.add(o.offset(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    private int clearing;

    private boolean inTheWay(BlockPos p) {
        BlockState b = level().getBlockState(p);
        BlockPos rel = p.subtract(origin);
        return !b.isAir() && !(plan.contains(p) && (b.is(Blocks.OBSIDIAN) || corner(rel) && b.isCollisionShapeFullBlock(level(), p)));
    }

    private static boolean corner(BlockPos rel) {
        return (rel.getX() == 0 || rel.getX() == 3) && (rel.getY() == 0 || rel.getY() == 4);
    }

    private Status buildTick() {
        switch (stage) {
            case 0 -> {
                if (begun() == 0) { // (else on with the one that was begun)
                    origin = findSite();
                }
                if (origin == null) {
                    return Status.FAILED;
                }
                plan.clear();
                for (int x = 0; x < 4; x++) {
                    plan.add(origin.offset(x, 0, 0)); // bottom row
                }
                for (int y = 1; y <= 3; y++) {
                    plan.add(origin.offset(0, y, 0)); // sides, bottom up
                    plan.add(origin.offset(3, y, 0));
                }
                plan.add(origin.offset(0, 4, 0)); // top: corners first, so the middle has a neighbour
                plan.add(origin.offset(3, 4, 0));
                plan.add(origin.offset(1, 4, 0));
                plan.add(origin.offset(2, 4, 0));
                stage = 1;
            }
            case 1 -> {
                Vec3 stand = Vec3.atBottomCenterOf(origin.offset(1, 0, -2)).add(0.5, 0, 0);
                if (Motor.horizontalDistance(self.position(), stand) > 0.6) {
                    motor.navigate(stand, 0.3, false);
                    if (Motor.horizontalDistance(self.position(), stand) < 1.5) {
                        motor.moveToward(stand);
                    }
                    return motor.stuckCount() > 6 ? Status.FAILED : Status.WORKING;
                }
                motor.stop();
                for (BlockPos p : room(origin)) { // the grass, the leaves, the edge of a slope
                    if (inTheWay(p)) {
                        BlockPos first = level().clip(new net.minecraft.world.level.ClipContext(self.getEyePosition(), Vec3.atCenterOf(p), net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, self)).getBlockPos();
                        p = level().getBlockState(first).isAir() || plan.contains(first) && !inTheWay(first) ? p : first; // (a leaf beside it, before a blade of grass)
                        note = "clears " + p.subtract(origin).toShortString() + " of " + level().getBlockState(p).getBlock() + " " + motor.mineDebug();
                        Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(p)));
                        motor.mine(p);
                        return ++clearing > 1200 ? Status.FAILED : Status.WORKING;
                    }
                }
                if (ticks % 3 != 0) {
                    return Status.WORKING;
                }
                BlockPos next = null;
                for (BlockPos p : plan) {
                    if (level().getBlockState(p).isAir()) {
                        next = p;
                        break;
                    }
                }
                if (next == null) {
                    stage = 2;
                    tries = 0;
                    return Status.WORKING;
                }
                boolean cornerSpot = corner(next.subtract(origin));
                int slot = slotOf(Items.OBSIDIAN);
                if (cornerSpot && count(Items.OBSIDIAN) < 14) {
                    slot = Equipment.pillarBlockSlot(self); // (the cheapest: not the crafting table)
                }
                if (slot < 0) {
                    return Status.FAILED;
                }
                Equipment.select(self, slot);
                note = "places " + next.subtract(origin).toShortString() + " tries " + tries + " beside " + level().getBlockState(next.west()).getBlock() + "/" + level().getBlockState(next.below()).getBlock() + "/" + level().getBlockState(next.east()).getBlock() + " of " + self.getMainHandItem();
                if (motor.placeBlockAt(next)) {
                    tries = 0;
                } else if (++tries > 40) {
                    return Status.FAILED;
                }
            }
            case 2 -> {
                // light it on the inside of the bottom row
                BlockPos floor = origin.offset(1, 0, 0);
                Vec3 top = new Vec3(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
                motor.stop();
                motor.lookAt(top);
                int fs = slotOf(Items.FLINT_AND_STEEL);
                if (fs < 0 || ++tries > 60) {
                    return Status.FAILED;
                }
                Equipment.select(self, fs);
                boolean used = motor.useOnTopFace(floor);
                note = "light used=" + used + " above=" + level().getBlockState(floor.above()) + " floor=" + level().getBlockState(floor)
                        + " hand=" + self.getMainHandItem() + " yaw=" + (int) self.getYRot() + " rel=" + self.blockPosition().subtract(origin).toShortString();
                if (isPortal(floor.above())) {
                    portalsBuilt++;
                    BlockPos inside = floor.above().immutable();
                    Bases.get(self.getServer()).addPortal(level().dimension(), inside);
                    Chat.say(self, Component.translatable("rlclones.chat.portal", inside.getX(), inside.getY(), inside.getZ()),
                            "PORTAL " + inside.getX() + " " + inside.getY() + " " + inside.getZ() + " dim=" + level().dimension().location());
                    return Status.DONE;
                }
            }
            default -> {
                return Status.DONE;
            }
        }
        return Status.WORKING;
    }

    // ================================================================== going through
    /** Walk into the portal and wait there until it takes us. */
    private Status enter(BlockPos portal) {
        if (!isPortal(portal)) {
            return Status.FAILED;
        }
        Vec3 c = Vec3.atBottomCenterOf(portal);
        if (Motor.horizontalDistance(self.position(), c) > 0.35 || Math.abs(self.getY() - portal.getY()) > 0.6) {
            Vec3 goal = c;
            if (enterSide > 0) {
                // the straight way in is shut (the frame, a wall, a drop): round to another face of the portal first, then in
                BlockPos front = portal.relative(Direction.from2DDataValue(enterSide % 4), 2);
                if (!isPortal(front) && Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(front)) > 1.3) {
                    goal = Vec3.atBottomCenterOf(front);
                }
            }
            motor.navigate(goal, goal == c ? 0.2 : 1.0, false);
            if (goal == c && Motor.horizontalDistance(self.position(), c) < 1.5) {
                motor.moveToward(c);
            }
            if (motor.stuckCount() > 8) {
                motor.resetStuck();
                if (++enterSide > 4) {
                    enterSide = 0;
                    return Status.FAILED; // all four faces tried
                }
            }
            return Status.WORKING;
        }
        enterSide = 0;
        motor.stop(); // standing in the purple: the trip starts in a few seconds
        return Status.WORKING;
    }

    /** Which face of the portal we try to go in by (0 = straight at it; 1..4 = round to the front on that side first). */
    private int enterSide;

    private Status visitTick() {
        if (visited() || level().dimension() != Level.OVERWORLD) {
            return Status.DONE;
        }
        BlockPos p = knownPortal(64);
        if (p == null) {
            return Status.FAILED;
        }
        homePortal = p;
        return enter(p);
    }

    /** Called right after the clone went through a portal. */
    /** The portal block closest to {@code at} (we come out next to / inside one). */
    @Nullable
    private BlockPos portalNear(BlockPos at, int r) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -r, -r), at.offset(r, r, r))) {
            if (isPortal(p) && !isPortal(p.below())) {
                double d = p.distSqr(at);
                if (d < bestD) {
                    bestD = d;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    /** What happened on the trips (diagnostics). */
    public final StringBuilder events = new StringBuilder();

    public void onArrived(ResourceKey<Level> from, long now) {
        if (events.length() < 600) {
            events.append(" arrived:").append(level().dimension().location().getPath()).append('@').append(now);
        }
        BlockPos near = portalNear(self.blockPosition(), 3);
        arrivedAt = near != null ? near : self.blockPosition();
        steppingOut = true;
        stuckOut = 0;
        returning = false;
        if (level().dimension() == Level.NETHER) {
            netherTrips++;
            if (self.getCloneBrain() != null) {
                self.getCloneBrain().setFlag(NETHER_FLAG);
            }
            Bases.get(self.getServer()).addPortal(Level.NETHER, arrivedAt);
            stayUntil = now + 200 + self.getRandom().nextInt(400); // a look around, then home when we feel like it
        } else {
            homeTrips++;
            stayUntil = Long.MIN_VALUE;
        }
        job = null;
    }

    public boolean busy() {
        return steppingOut || returning;
    }

    /** Stepping out of the portal we came through, and the way home from the Nether. Returns true while moving. */
    public boolean travelTick(long now, boolean threatened) {
        if (steppingOut) {
            if (arrivedAt == null || !isPortal(self.blockPosition()) && !isPortal(self.blockPosition().above())) {
                if (events.length() < 600) {
                    events.append(" out@").append(now);
                }
                steppingOut = false; // out of the purple: no bouncing straight back
                return false;
            }
            if (++stuckOut > 160) {
                steppingOut = false; // could not get out: let the rest of the brain find a way
                return false;
            }
            int turn = stuckOut / 40; // no luck one way for two seconds: try the next direction first
            for (int dist = 1; dist <= 2; dist++) {
                for (int k = 0; k < 4; k++) {
                    Direction d = Direction.from2DDataValue((k + turn) % 4);
                    BlockPos out = self.blockPosition().relative(d, dist);
                    if (level().getBlockState(out).getCollisionShape(level(), out).isEmpty() && level().getBlockState(out.above()).getCollisionShape(level(), out.above()).isEmpty()
                            && !isPortal(out) && level().getFluidState(out).isEmpty()
                            && level().getBlockState(out.below()).isFaceSturdy(level(), out.below(), Direction.UP)) {
                        motor.moveToward(Vec3.atBottomCenterOf(out));
                        debug = "stepping out to " + out.toShortString() + " from " + self.position() + " v=" + self.getDeltaMovement() + " t=" + stuckOut;
                        return true;
                    }
                }
            }
            motor.moveDirection(self.getLookAngle());
            return true;
        }
        if (level().dimension() == Level.NETHER && self.controller() != null && self.controller().endgame().hasWork(now)) {
            return false; // it has business here, and goes home by itself when that is done
        }
        if (level().dimension() == Level.NETHER && arrivedAt != null && !returning && now <= stayUntil && !threatened
                && self.position().distanceTo(Vec3.atCenterOf(arrivedAt)) > 10) {
            // a first look round the Nether: never so far from the way home that it cannot be found again
            motor.navigate(Vec3.atBottomCenterOf(arrivedAt), 3.0, false);
            debug = "keeping near the portal " + arrivedAt.toShortString();
            return true;
        }
        if (level().dimension() == Level.NETHER && arrivedAt != null
                && (returning || now > stayUntil || threatened || self.getHealth() < self.getMaxHealth() * 0.5f)) {
            if (!returning && events.length() < 600) {
                events.append(" home@").append(now);
            }
            returning = true;
            Status st = enter(arrivedAt);
            debug = "home via " + arrivedAt.toShortString() + " portal=" + isPortal(arrivedAt) + " st=" + st + " at=" + self.blockPosition().toShortString()
                    + " stuck=" + motor.stuckCount();
            if (st == Status.FAILED) {
                BlockPos other = portalNear(arrivedAt, 6);
                if (other == null) {
                    other = knownPortal(64);
                }
                if (other == null) {
                    returning = false;
                    return false;
                }
                arrivedAt = other;
            }
            return true;
        }
        return false;
    }

    /** Running from monsters with a portal nearby: through it (works both ways). */
    public boolean escape() {
        BlockPos p = knownPortal(16);
        if (p == null) {
            return false;
        }
        if (enter(p) == Status.FAILED) {
            return false;
        }
        boolean inside = isPortal(self.blockPosition());
        if (inside && !inPortal) {
            portalEscapes++;
        }
        inPortal = inside;
        return true;
    }

    public void reset() {
        job = null;
        steppingOut = false;
        returning = false;
    }
}
