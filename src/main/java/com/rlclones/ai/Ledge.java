package com.rlclones.ai;

import com.rlclones.ai.strategy.Option;
import com.rlclones.clone.ClonePlayer;
import com.rlclones.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Over a drop with enemies at its foot. A sword reaches three blocks, a zombie one and a half (feet to feet): from the edge they are hit and cannot
 * hit back. Whoever is out of the sword's reach is shot at; and what is left is gone down to by as many as they are, all at once - not one after the
 * other, each to be killed by the whole crowd.
 */
public final class Ledge {
    public enum Say {NOTHING, HOLD, SHOOT}

    /** Everybody by this crowd goes down now. */
    private record Go(ResourceKey<Level> dimension, Vec3 at, long until) {
    }

    private static final List<Go> GOES = new ArrayList<>();
    /** So far down (feet to feet) a melee enemy cannot hit us. */
    private static final double CLEAR = 1.6;
    /** Nobody came within reach for so long: what else can be done? */
    private static final int QUIET = 60;
    /** After so long the company that is there has to do. */
    private static final int PATIENCE = 600;

    private final ClonePlayer self;
    private final Perception perception;
    private final Motor motor;

    /** Those seen down there, and when. */
    private final java.util.Map<LivingEntity, Long> known = new java.util.LinkedHashMap<>();
    private int quiet;
    private int waited;
    private long lastTick;
    private long alone;
    private long shotAt = -1;
    public int hits;
    public String debug = "";

    public Ledge(ClonePlayer self, Perception perception, Motor motor) {
        this.self = self;
        this.perception = perception;
        this.motor = motor;
    }

    public static void clear() {
        GOES.clear();
    }

    /** What to do about the enemies below, this tick; NOTHING: the ordinary fight. */
    public Say tick(Entity target, long now) {
        if (now - lastTick > 40) {
            quiet = waited = 0;
            known.clear();
        }
        if (!target.isAlive() || !under(target) || !self.onGround() || self.isInWater() || self.isPassenger() || now < alone) {
            return Say.NOTHING;
        }
        List<LivingEntity> below = new ArrayList<>();
        for (Perception.Seen s : Senses.threats(perception, self, now, 14)) {
            if (!(s.entity instanceof LivingEntity e) || !e.isAlive()) {
                continue;
            }
            if (under(e)) {
                known.put(e, now);
            } else if (e.distanceTo(self) < 6) {
                debug = "one up here";
                return Say.NOTHING; // that one first, the ordinary way
            }
        }
        // (crouched on the brink one sees but the foremost of them: the others are still there, and heard)
        for (net.minecraft.world.entity.Mob m : self.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, target.getBoundingBox().inflate(6, 3, 6),
                m -> m.isAlive() && under(m) && Senses.isHostileTo(m, self))) {
            known.put(m, now);
        }
        known.entrySet().removeIf(k -> now - k.getValue() > 600 || !k.getKey().isAlive() || !under(k.getKey()) || k.getKey().distanceToSqr(target) > 144);
        below.addAll(known.keySet());
        if (below.isEmpty()) {
            return Say.NOTHING;
        }
        GOES.removeIf(g -> now >= g.until);
        if (GOES.stream().anyMatch(g -> g.dimension == self.level().dimension() && g.at.distanceToSqr(target.position()) < 144)) {
            debug = "down, all together";
            if (motor.stuckCount() >= 2) {
                return Say.NOTHING;
            }
            motor.navigate(target.position(), 1.5, true); // (no strafing about up here while the others are down already)
            return Say.HOLD;
        }
        lastTick = now;
        waited++;
        Vec3 stand = null;
        LivingEntity victim = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : below) {
            if (self.controller().ground().area(e)) {
                continue; // (a creeper is not drawn to the foot of our wall)
            }
            Vec3 at = edgeOver(e);
            if (at != null && at.distanceToSqr(self.position()) < best) {
                best = at.distanceToSqr(self.position());
                stand = at;
                victim = e;
            }
        }
        if (victim != null) {
            quiet = waited = 0;
            debug = "hits from the edge";
            motor.sneak(true);
            if (best > 0.04) {
                motor.movePrecisely(stand);
            } else {
                motor.stop();
            }
            motor.lookAt(top(victim));
            if (motor.swordReady() && motor.withinReach(victim) && motor.canHit(victim)) {
                motor.attack(victim);
                hits++;
            }
            return Say.HOLD;
        }
        if ((Equipment.rangedSlot(self) >= 0 || Equipment.offhandRanged(self)) && perception.canSee(target)) {
            debug = "shoots from above";
            shotAt = now;
            return Say.SHOOT;
        }
        int need = Math.max(self.controller().defense().required(target), Math.min(6, below.size()));
        if (++quiet < (need > 1 ? QUIET : 1)) { // (seeing us they come to the foot of it by themselves)
            debug = "lets them come";
            return hold(target);
        }
        if (lower(below)) {
            debug = "digs down within reach";
            return Say.HOLD;
        }
        int ready = company(target);
        if (ready >= need && motor.pathTo(target.position()) != null) {
            GOES.add(new Go(self.level().dimension(), target.position(), now + 160));
            debug = "down, all together: " + ready + " to " + below.size();
            motor.navigate(target.position(), 1.5, true);
            return Say.HOLD;
        }
        if (waited > PATIENCE) {
            alone = now + 400; // ponytail: nobody comes and nothing gets at them; better than standing here for good
            waited = 0;
            return Say.NOTHING;
        }
        debug = "waits for company, " + ready + " of " + need;
        return hold(target);
    }

    /** Too far down to hit us. (One of them thrown up by our own blow is still one of them down there: taken for one up here it got a leap at it, over the edge.) */
    private boolean under(Entity e) {
        double thrown = !e.onGround() && e instanceof LivingEntity l && known.containsKey(l) ? 1.3 : 0;
        return e.getY() - thrown <= self.getY() - CLEAR;
    }

    /** Up here with all of them below, and nobody has hurt us: no reason to run (with no way out that ended in a last stand, down among them). */
    public boolean holds(long now) {
        return now - lastTick <= 20 && (self.getLastHurtByMob() == null || self.tickCount - self.getLastHurtByMobTimestamp() > 60);
    }

    /** This very tick nothing but a shot will do. */
    public boolean shooting() {
        return shotAt == self.level().getGameTime();
    }

    /** In sight on the brink: they gather at the foot of it. */
    private Say hold(Entity target) {
        motor.sneak(true);
        BlockPos brink = brink(target);
        if (brink != null && Motor.horizontalDistance(self.position(), Vec3.atBottomCenterOf(brink)) > 0.3) {
            motor.movePrecisely(Vec3.atBottomCenterOf(brink));
        } else {
            motor.stop();
        }
        motor.lookAt(target);
        return Say.HOLD;
    }

    /** Those who are in this fight with us, up here or down there already. */
    private int company(Entity target) {
        int n = 0;
        for (Player p : self.level().players()) {
            if (p == self || p instanceof ClonePlayer c && c.isAiEnabled() && c.isAlive() && Senses.isAllyOf(c, self) && c.getHealth() >= c.getMaxHealth() * 0.5f
                    && c.distanceToSqr(target) < 256 && c.controller().option() == Option.FIGHT
                    && c.controller().target() != null && c.controller().target().distanceToSqr(target) < 100 /* (not one with a fight of its own behind the next wall) */) {
                n++;
            }
        }
        return n;
    }

    private static Vec3 top(LivingEntity e) {
        AABB box = e.getBoundingBox();
        return new Vec3(e.getX(), box.maxY - Math.min(0.3, box.getYsize() * 0.2), e.getZ());
    }

    private boolean solid(BlockPos p) {
        return self.level().getBlockState(p).isFaceSturdy(self.level(), p, net.minecraft.core.Direction.UP);
    }

    private boolean free(BlockPos p) {
        return self.level().getBlockState(p).getCollisionShape(self.level(), p).isEmpty() && self.level().getFluidState(p).isEmpty();
    }

    /** The nearest place up here from where the sword gets at this one (leaning out over the edge, crouched); null when there is none. */
    @org.jetbrains.annotations.Nullable
    private Vec3 edgeOver(LivingEntity e) {
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
        if (self.getY() - e.getBoundingBox().maxY > 1.8 || Motor.horizontalDistance(self.position(), e.position()) > 6) {
            return null;
        }
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-3, 0, -3), feet.offset(3, 0, 3))) {
            Vec3 middle = Vec3.atBottomCenterOf(p);
            double far = middle.distanceTo(self.position());
            if (far >= bestDistance || !solid(p.below()) || !free(p) || !free(p.above())) {
                continue;
            }
            Vec3 out = e.position().subtract(middle).multiply(1, 0, 1);
            Vec3 at = out.lengthSqr() < 0.01 ? middle : middle.add(out.normalize().scale(0.35));
            Vec3 eye = at.add(0, 1.27, 0); // (crouched)
            if (Motor.closestPoint(e.getBoundingBox(), eye).distanceTo(eye) > self.getEntityReach() - 0.1
                    || self.level().clip(new ClipContext(eye, top(e), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).getType() != HitResult.Type.MISS
                    || !self.level().getEntitiesOfClass(Player.class, new AABB(p), o -> o != self).isEmpty()
                    || far > 1.2 && self.level().clip(new ClipContext(self.position().add(0, 0.5, 0), at.add(0, 0.5, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).getType() != HitResult.Type.MISS) {
                continue;
            }
            bestDistance = far;
            best = at;
        }
        return best;
    }

    /** The cell on the brink nearest to them, up here; null when we stand on it or there is none. */
    @org.jetbrains.annotations.Nullable
    private BlockPos brink(Entity target) {
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-4, 0, -4), feet.offset(4, 0, 4))) {
            double far = Motor.horizontalDistance(Vec3.atBottomCenterOf(p), target.position());
            if (far < bestDistance && solid(p.below()) && free(p) && free(p.above()) && overDrop(p)) {
                bestDistance = far;
                best = p.immutable();
            }
        }
        return best;
    }

    private boolean overDrop(BlockPos p) {
        for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            if (free(q) && free(q.above()) && free(q.below()) && free(q.below(2))) {
                return true;
            }
        }
        return false;
    }

    /** They stand at the foot of it, and it is too high for the sword: a step down into our own floor, on the brink. */
    private boolean lower(List<LivingEntity> below) {
        double top = below.stream().mapToDouble(Entity::getY).max().orElse(self.getY());
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ()), floor = feet.below();
        var state = self.level().getBlockState(floor);
        Vec3 middle = Vec3.atBottomCenterOf(feet);
        if (free(floor) && solid(floor.below()) && Motor.horizontalDistance(self.position(), middle) < 0.8 && self.getY() - top > 2.5) {
            motor.movePrecisely(middle); // dug: in (not held up by the rim of the next block, as one is who crouches)
            return true;
        }
        var bases = com.rlclones.clone.Bases.get(self.getServer());
        if (self.getY() - top < 3.5 || self.getY() - top > 8 || !overDrop(feet) || !solid(floor.below()) || below.stream().noneMatch(e -> Motor.horizontalDistance(e.position(), self.position()) < 3)
                || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || state.hasBlockEntity() || state.getDestroySpeed(self.level(), floor) < 0 || state.getDestroySpeed(self.level(), floor) > 5
                || !Equipment.canHarvest(self, state) || bases.isStairTread(self.level().dimension(), floor) || bases.nearest(self.level().dimension(), self.position(), 8) != null) {
            return false;
        }
        for (var d : net.minecraft.core.Direction.values()) {
            if (!self.level().getFluidState(floor.relative(d)).isEmpty()) {
                return false;
            }
        }
        if (Motor.horizontalDistance(self.position(), middle) > 0.15) {
            motor.sneak(true);
            motor.movePrecisely(middle);
            return true;
        }
        motor.stop();
        Equipment.select(self, Equipment.bestToolSlot(self, state));
        motor.mine(floor);
        return true;
    }
}
