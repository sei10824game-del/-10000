package com.rlclones.ai;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Three or more of us against one strong enemy that has to come close to hurt. What has just been hit cannot be hurt again for half a second (it is red so
 * long): more than two or three swords at a time are wasted, and whoever stands in its reach without hitting only gets killed. So a few strike in turn, each
 * as the red of the last blow fades and out of a jump if there is time for one; the one it is after leads it about; the wounded eat; the others keep
 * out of its reach, shoot if they can, and step in when a place is free - or go to another one that has a place.
 */
public final class Pack {
    /** Swords on one enemy. A sword is ready again after 12 ticks and it can be hurt every 10: two keep it up, the third is there when one of them has to run. */
    private static final int PLACES = 3;
    /** From the start of a jump to where it falls again (only a falling blow is a critical one). */
    private static final int JUMP = 7;

    /** The round it is led on: those in the middle reach it all the way (running straight, it is as quick as they are, and they never catch up with it). */
    private static final double ROUND = 4.5;

    private static final class Fight {
        /** Those here, and those with a place among the strikers: when they last said so. */
        final Map<ClonePlayer, Long> here = new LinkedHashMap<>(), on = new LinkedHashMap<>();
        ClonePlayer next;
        /** Round this it is led. */
        Vec3 middle;
        long ledAt;
        long nextUntil, pruned;

        void prune(long now) {
            if (pruned != now) {
                pruned = now;
                here.entrySet().removeIf(e -> now - e.getValue() > 10 || now < e.getValue() || !e.getKey().isAlive());
                on.entrySet().removeIf(e -> now - e.getValue() > 5 || now < e.getValue() || !e.getKey().isAlive());
                if (next != null && (now >= nextUntil || !on.containsKey(next))) {
                    next = null;
                }
            }
        }
    }

    private static final Map<Entity, Fight> FIGHTS = new WeakHashMap<>();

    private final ClonePlayer self;
    private final Perception perception;
    private final Motor motor;
    private long shotAt = -1;
    private Vec3 course;
    private long courseAt;
    private Entity elsewhere;
    public int blows, leads, meals;
    public String debug = "";

    public Pack(ClonePlayer self, Perception perception, Motor motor) {
        this.self = self;
        this.perception = perception;
        this.motor = motor;
    }

    public static void clear() {
        FIGHTS.clear();
    }

    /** The next shot is the pack's order: stay back and use the bow. */
    public boolean shooting() {
        return shotAt == self.level().getGameTime();
    }

    /** Another strong one with a place free, while there is none here; asked once. */
    public Entity elsewhere() {
        Entity e = elsewhere;
        elsewhere = null;
        return e;
    }

    /** So close (gap between the bodies) its blows land: what the game goes by for a body of that width. */
    public static double reach(Entity foe) {
        double w = foe.getBbWidth();
        return Math.sqrt(w * w * 4 + 0.6) - w / 2 - 0.3;
    }

    public Ledge.Say tick(Entity target, long now) {
        if (!(target instanceof LivingEntity foe) || !foe.isAlive() || self.isInWater() || self.isInLava() || self.isPassenger() || self.onClimbable()
                || self.distanceToSqr(foe) > 20 * 20 || self.controller().defense().required(foe) < 2 || !self.controller().ground().highUseful(foe)) {
            return Ledge.Say.NOTHING;
        }
        Fight f = FIGHTS.computeIfAbsent(foe, x -> new Fight());
        f.prune(now);
        f.here.put(self, now);
        if (f.here.size() < 3) {
            return Ledge.Say.NOTHING;
        }
        double gap = Senses.gap(self, foe), reach = reach(foe);
        if (foe instanceof Mob m && m.getTarget() == self && gap < reach + 1.5) { // (no further: it is to come along, not to lose us and stand among the others)
            f.on.remove(self);
            if (lead(foe, f, now)) {
                leads++;
                debug = "leads it about";
                return Ledge.Say.HOLD;
            }
            return Ledge.Say.NOTHING; // the back to the wall: the ordinary fight
        }
        course = null;
        boolean mends = self.getFoodData().getFoodLevel() >= 18 || Equipment.bestFoodSlot(self) >= 0;
        float health = self.getHealth() / self.getMaxHealth();
        boolean place = f.on.containsKey(self) ? gap < 8 && (health > 0.35f || !mends) : f.on.size() < PLACES && gap < 8 && (health > 0.6f || !mends);
        if (place) {
            f.on.put(self, now);
            boolean ready = motor.swordReady();
            if (ready && f.next == null && gap < 4) {
                f.next = self;
                f.nextUntil = now + 12;
            }
            if (ready && (f.next == self || gap >= 4)) {
                strike(foe, gap, f);
            } else {
                debug = "between blows";
                keepAt(foe, gap, reach + 0.5, now);
            }
            return Ledge.Say.HOLD;
        }
        f.on.remove(self);
        if ((now + self.getId()) % 20 == 0) {
            for (Perception.Seen s : Senses.threats(perception, self, now, 24)) {
                if (s.entity != foe && self.controller().defense().required(s.entity) >= 2) {
                    Fight g = FIGHTS.get(s.entity);
                    if (g == null || g.on.size() < PLACES) {
                        elsewhere = s.entity;
                        break;
                    }
                }
            }
        }
        if (gap > reach + 2 && eats()) {
            debug = "eats";
            keepAt(foe, gap, reach + 4, now);
            return Ledge.Say.HOLD;
        }
        if (gap > reach + 1.5 && (Equipment.rangedSlot(self) >= 0 || Equipment.offhandRanged(self)) && perception.canSee(foe)) {
            debug = "shoots over them";
            shotAt = now;
            return Ledge.Say.SHOOT;
        }
        debug = "waits for a place";
        keepAt(foe, gap, reach + 2, now);
        return Ledge.Say.HOLD;
    }

    /** Our blow is the next one: there as the red fades, out of a jump if there is time for one. */
    private void strike(LivingEntity foe, double gap, Fight f) {
        debug = "strikes" + (gap > 5 ? " far" : !motor.withinReach(foe) ? " closing" : foe.hurtTime > 0 ? " red" : !self.onGround() ? " in the air" : motor.canHit(foe) ? " hits" : " aims");
        int red = foe.hurtTime;
        motor.lookAt(foe);
        if (gap > 5) {
            motor.navigate(foe.position(), 1.0, true);
            return;
        }
        boolean near = motor.withinReach(foe);
        if (!near) {
            Vec3 goes = foe.position().subtract(foe.xo, foe.yo, foe.zo).multiply(1, 0, 1);
            motor.moveToward(foe.position().add(goes.scale(Math.min(8, gap * 3)))); // where it will be, not where it is
            motor.sprint(true);
        } else {
            motor.stop();
        }
        if (self.onGround()) {
            if (red > 2 && red <= JUMP && gap < 3.2) {
                motor.sprint(false);
                motor.jump();
                return;
            }
            if (red > 0) {
                return;
            }
        } else if (red > 0 || self.getDeltaMovement().y >= 0 && red == 0 && self.fallDistance <= 0 && near) {
            return; // still going up: the harder blow is three ticks away
        }
        if (near && motor.canHit(foe)) {
            motor.sprint(false);
            motor.attack(foe);
            blows++;
            f.next = null;
        }
    }

    /** So far from it, and out of the reach of the others too; facing it, and round to its back. */
    private void keepAt(LivingEntity foe, double gap, double far, long now) {
        motor.lookAt(foe);
        Vec3 off = Vec3.ZERO;
        for (Perception.Seen s : Senses.threats(perception, self, now, 8)) {
            double g = Senses.gap(self, s.entity), clear = s.entity == foe ? far : reach(s.entity) + 0.7;
            if (g < clear) {
                off = off.add(self.position().subtract(s.entity.position()).multiply(1, 0, 1).normalize().scale(clear - g + 0.2));
            }
        }
        if (off.lengthSqr() > 0.01) {
            motor.moveDirection(off);
            motor.sprint(false);
        } else if (gap > far + 6) {
            motor.navigate(foe.position(), 1.0, true);
        } else if (gap > far + 1.2) {
            motor.moveToward(foe.position());
            motor.sprint(gap > far + 3);
        } else {
            Vec3 out = self.position().subtract(foe.position()).multiply(1, 0, 1).normalize(), look = foe.getLookAngle().multiply(1, 0, 1).normalize();
            if (out.dot(look) > -0.3) {
                motor.moveDirection(out.yRot(look.cross(out).y > 0 ? 1.4f : -1.4f)); // (before its face: round to the side we are nearer to)
            } else {
                motor.stop();
            }
        }
    }

    /** It is after us: round and about, where there is room, not into the others and away from the rest of them. */
    private boolean lead(LivingEntity foe, Fight f, long now) {
        if (f.middle == null || now - f.ledAt > 60 || f.middle.distanceToSqr(foe.position()) > 12 * 12) {
            f.middle = foe.position();
        }
        f.ledAt = now;
        if (course == null || now - courseAt >= 5 || self.horizontalCollision) {
            Vec3 away = self.position().subtract(foe.position()).multiply(1, 0, 1).normalize();
            Vec3 best = null;
            double most = -1e9;
            boolean close = Senses.gap(self, foe) < reach(foe) + 0.8; // first of all out of its reach, the round comes after
            for (int k = -3; k <= 3; k++) {
                Vec3 dir = away.yRot(k * 0.6f);
                if (!open(dir)) {
                    continue;
                }
                Vec3 there = self.position().add(dir.scale(4));
                double score = there.distanceTo(foe.position()) * (close ? 3 : 1) + (course == null ? 0 : course.dot(dir)) - Math.max(0, there.distanceTo(f.middle) - ROUND) * 1.5;
                for (Perception.Seen s : Senses.threats(perception, self, now, 12)) {
                    if (s.entity != foe) {
                        score -= Math.max(0, reach(s.entity) + 3 - s.entity.position().distanceTo(there)) * 2;
                    }
                }
                if (score > most) {
                    most = score;
                    best = dir;
                }
            }
            course = best;
            courseAt = now;
        }
        if (course == null) {
            return false;
        }
        motor.lookAt(self.getEyePosition().add(course.scale(4)));
        motor.moveDirection(course);
        motor.sprint(true);
        if (self.onGround() && self.isSprinting() && Senses.gap(self, foe) < reach(foe) + 1 && self.getLookAngle().multiply(1, 0, 1).normalize().dot(course) > 0.9) {
            motor.jump(); // (leaping along is a quarter faster than running)
        }
        return true;
    }

    private boolean open(Vec3 dir) {
        for (int d = 2; d <= 4; d += 2) {
            if (!self.controller().ground().safe(BlockPos.containing(self.position().add(dir.scale(d)).add(0, 0.1, 0)))) {
                return false;
            }
        }
        return true;
    }

    /** Hurt and out of its reach: a bite, so the wounds close. */
    private boolean eats() {
        if (self.isUsingItem() && self.getUseItem().isEdible()) {
            return true;
        }
        if (self.getHealth() >= self.getMaxHealth() * 0.8f || !self.canEat(false)) {
            return false;
        }
        int slot = Equipment.bestFoodSlot(self);
        if (slot < 0) {
            return false;
        }
        Equipment.select(self, slot);
        if (!motor.useHeldItem(InteractionHand.MAIN_HAND) || !self.isUsingItem()) {
            return false;
        }
        meals++;
        return true;
    }
}
