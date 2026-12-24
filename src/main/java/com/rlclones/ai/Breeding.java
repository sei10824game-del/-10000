package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.ai.strategy.Option;
import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;

/** Breeding needs two healthy, provisioned allies; local shortages take precedence over population growth. */
public final class Breeding {
    public enum Status {WORKING, DONE, FAILED}
    public static final int FOOD_NEEDED = 3;
    public static final int HUNGER_NEEDED = 16;
    public static final int FOOD_COST = 4;
    public static final int PARTNER_RANGE = 64;
    /** Unchanged: both parents and their child wait one full Minecraft day. */
    public static final int COOLDOWN = 24000;

    private final ClonePlayer self;
    private final Motor motor;
    @Nullable private Player partner;
    private int ticks;
    public int children;
    public String debug = "";

    public Breeding(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    public static boolean eligible(Player p) {
        CloneManager m = CloneManager.peek();
        return p.isAlive() && !p.isRemoved() && (m == null || !m.coolingDown(p))
                && !p.isSpectator() && !(p instanceof ClonePlayer c && c.isCreative())
                && p.getFoodData().getFoodLevel() >= HUNGER_NEEDED && FoodAid.foodItems(p) >= FOOD_NEEDED;
    }

    /** Use Minecraft's entity-section lookup, then prefer an eligible ally already approaching us. */
    @Nullable
    private Player findPartner() {
        CloneManager m = CloneManager.peek();
        if (m == null) return null;
        ClonePlayer best = null;
        boolean bestMutual = false;
        double bestDistance = PARTNER_RANGE * PARTNER_RANGE;
        for (ClonePlayer c : self.serverLevel().getEntitiesOfClass(ClonePlayer.class, self.getBoundingBox().inflate(PARTNER_RANGE))) {
            if (c == self || !eligible(c) || c.getHealth() < c.getMaxHealth() * .75f
                    || !com.rlclones.clone.CloneMobs.compatible(c, self) || !Senses.isAllyOf(c, self)) continue;
            double distance = c.distanceToSqr(self);
            if (distance >= PARTNER_RANGE * PARTNER_RANGE) continue;
            boolean busy = c.controller().option() == Option.BREED;
            boolean mutual = busy && c.controller().breeding().partner == self;
            if (busy && !mutual) continue;
            if (m.breedingPriority(c) <= 0) continue;
            if (best == null || (mutual && !bestMutual)
                    || (mutual == bestMutual && distance < bestDistance)) {
                best = c; bestMutual = mutual; bestDistance = distance;
            }
        }
        return best;
    }

    public float priority() {
        CloneManager m = CloneManager.peek();
        return m == null ? 0f : m.breedingPriority(self);
    }

    /** Eat normally before attempting to breed, but leave a reserve after one meal. */
    public boolean wantsPreparation() {
        CloneManager m = CloneManager.peek();
        int hunger = self.getFoodData().getFoodLevel();
        return m != null && m.isBreeding() && !CloneManager.battleRoyaleOn()
                && !m.coolingDown(self) && !self.isCreative() && !self.isSpectator()
                && self.getHealth() >= self.getMaxHealth() * .75f
                && hunger >= 12 && hunger < HUNGER_NEEDED && FoodAid.foodItems(self) > FOOD_NEEDED
                && m.clones().size() < Config.cloneLimit() && priority() >= .90f && findPartner() != null;
    }

    public boolean canStart() {
        CloneManager m = CloneManager.peek();
        return m != null && m.isBreeding() && !CloneManager.battleRoyaleOn() && eligible(self)
                && self.getHealth() >= self.getMaxHealth() * .75f
                && m.clones().size() < Config.cloneLimit() && priority() > 0 && findPartner() != null;
    }

    public void begin() {
        partner = findPartner();
        ticks = 0;
        motor.resetStuck();
    }

    public Status tick() {
        Player p = partner;
        CloneManager m = CloneManager.peek();
        if (p == null || m == null || !m.isBreeding() || CloneManager.battleRoyaleOn()
                || !eligible(self) || !eligible(p) || p.level() != self.level()
                || self.getHealth() < self.getMaxHealth() * .75f || p.getHealth() < p.getMaxHealth() * .75f
                || priority() <= 0 || (p instanceof ClonePlayer c && m.breedingPriority(c) <= 0)
                || !Senses.isAllyOf(p, self) || ++ticks > 1200) {
            partner = null;
            return Status.FAILED;
        }
        if (p.distanceTo(self) > 2.5) {
            motor.navigate(p.position(), 1.5, p.distanceTo(self) > 12);
            if (motor.stuckCount() > 8) { partner = null; return Status.FAILED; }
            return Status.WORKING;
        }
        motor.stop();
        motor.lookAt(p);
        ClonePlayer child = m.breed(self, p);
        partner = null;
        if (child == null) return Status.FAILED;
        children++;
        debug = "child " + child.getGameProfile().getName() + " with " + p.getGameProfile().getName();
        return Status.DONE;
    }
}
