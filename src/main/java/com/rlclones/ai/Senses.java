package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.ai.brain.Brain;
import com.rlclones.ai.brain.EnemyKnowledge;
import com.rlclones.ai.combat.CombatAction;
import com.rlclones.ai.combat.CombatState;
import com.rlclones.ai.strategy.Option;
import com.rlclones.ai.strategy.StrategyState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns what an observer perceives into discrete RL states. The same functions are used for the clone itself
 * and for any other agent it watches, so observed experience maps 1:1 onto its own state space.
 */
public final class Senses {
    /** Box gap at which a player's 3-block reach still connects (eye is 0.3 inside the own box). */
    public static final double REACH_GAP = 2.6;
    private static final Set<EntityType<?>> FOOD_ANIMALS = Set.of(EntityType.COW, EntityType.PIG, EntityType.CHICKEN,
            EntityType.SHEEP, EntityType.RABBIT, EntityType.MOOSHROOM, EntityType.COD, EntityType.SALMON);

    private Senses() {
    }

    public static boolean isAgent(Entity e) {
        return e instanceof ServerPlayer p && !p.isSpectator() && p.isAlive();
    }

    /** A player or clone on our side (same team, and no battle royale going on). */
    public static boolean isAllyOf(Entity e, Entity agent) {
        return isAgent(e) && !rivals(e, agent);
    }

    public static String teamOf(Entity p) {
        return p instanceof com.rlclones.clone.ClonePlayer c ? c.cloneTeam() : com.rlclones.clone.ClonePlayer.DEFAULT_TEAM;
    }

    /** Two players / clones that fight each other: different clone teams, or everybody during a battle royale. */
    public static boolean rivals(Entity a, Entity b) {
        if (!(a instanceof Player pa) || !(b instanceof Player pb) || a == b) {
            return false;
        }
        if (!com.rlclones.clone.ClonePlayer.playersFight() || !com.rlclones.clone.CloneManager.battleRoyaleOn() && teamOf(pa).equals(teamOf(pb))) {
            return false; // (the usual answer, asked of everybody in sight every tick: before the slow reads of health and game mode)
        }
        if (!pa.isAlive() || pa.isSpectator() || pb.isSpectator()) {
            return false;
        }
        return !pa.isCreative() && !pb.isCreative(); // creative players / helpers are not part of the fight
    }

    /** Hostile = monster that is not neutral, or any mob currently targeting a player/clone or that hurt the agent. */
    public static boolean isHostileTo(Entity e, LivingEntity agent) {
        if (e instanceof Player) {
            return agent != null && rivals(e, agent);
        }
        if (!(e instanceof Mob m) || !m.isAlive() || m.isRemoved()) {
            return false;
        }
        if (com.rlclones.clone.CloneMobs.playerSide(m)) {
            return false; // a clone mob (our own body, or another) is on our side
        }
        if(agent instanceof com.rlclones.clone.ClonePlayer c&&c.controller().defense().marked(e,agent.level().getGameTime()))return true;
        if (m.getTarget() instanceof Player || com.rlclones.clone.CloneMobs.playerSide(m.getTarget())) {
            return true;
        }
        if (agent != null && agent.getLastHurtByMob() == m) {
            return true;
        }
        if (e instanceof NeutralMob || e instanceof net.minecraft.world.entity.monster.piglin.Piglin && agent != null && net.minecraft.world.entity.monster.piglin.PiglinAi.isWearingGold(agent)) {
            return false;
        }
        if (e instanceof Enemy) {
            return true;
        }
        // a mob of a kind that is no Enemy (a modded one...) but has been seen hurting people again and again is hostile all the same
        if (agent instanceof com.rlclones.clone.ClonePlayer c && c.getCloneBrain() != null) {
            EnemyKnowledge k = c.getCloneBrain().knowledgeIfPresent(Perception.typeId(e));
            return k != null && k.meleeDamage.count() + k.rangedDamage.count() + k.blastRadius.count() >= 2;
        }
        return false;
    }

    public static boolean isFoodAnimal(Entity e) {
        // never hunt someone's named or leashed animals
        return e instanceof Mob m && m.isAlive() && !m.isBaby() && !m.hasCustomName() && !m.isLeashed() && FOOD_ANIMALS.contains(e.getType())
                && !com.rlclones.clone.CloneMobs.playerSide(e) // (a clone mob is one of us, not dinner)
                && !(e instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame())
                && !Animals.protectedAnimal(e); // the last two of a pen stay alive
    }

    public static double gap(Entity a, Entity b) {
        return gap(a.getBoundingBox(), b.getBoundingBox());
    }

    public static double gap(AABB a, AABB b) {
        double dx = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double dy = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double dz = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static boolean isWindingUp(Entity enemy) {
        if (enemy instanceof Creeper c) {
            return c.getSwellDir() > 0 || c.isIgnited();
        }
        return enemy instanceof LivingEntity le && le.isUsingItem();
    }

    // ------------------------------------------------------------------ combat

    public static int combatState(Player agent, Entity enemy, EnemyKnowledge k, long ticksSinceEnemyAttack, int crowd) {
        double g = gap(agent, enemy);
        double rm = Math.max(0.2, k.meleeRange.get());
        double ranged = k.has(EnemyKnowledge.RANGED) ? Math.max(6.0, k.rangedRange.get()) : 6.0;
        int dist;
        if (g <= rm * 0.6) {
            dist = 0;
        } else if (g <= rm) {
            dist = 1;
        } else if (g <= Math.max(rm, REACH_GAP)) {
            dist = 2;
        } else if (g <= ranged) {
            dist = 3;
        } else {
            dist = 4;
        }
        float strength = agent.getAttackStrengthScale(0.5F);
        int own = strength < 0.5F ? 0 : strength < 0.9F ? 1 : 2;
        double cd = Math.max(5.0, k.cooldown());
        int enemyReady = ticksSinceEnemyAttack < cd * 0.5 ? 0 : ticksSinceEnemyAttack < cd ? 1 : 2;
        float hpFrac = agent.getHealth() / Math.max(1f, agent.getMaxHealth());
        int hp = hpFrac <= 0.35f ? 0 : hpFrac <= 0.7f ? 1 : 2;
        int windup = isWindingUp(enemy) ? 1 : 0;
        int crowdBin = crowd <= 1 ? 0 : crowd <= 3 ? 1 : 2;
        double dy = enemy.getY() - agent.getY();
        int elev = dy < -1.5 ? 0 : dy > 1.5 ? 2 : 1;
        return CombatState.encode(dist, own, enemyReady, hp, windup, crowdBin, elev, com.rlclones.ai.combat.Terrain.state(agent.level(), agent.blockPosition()));
    }

    /** Number of hostiles the observer can see within 6 blocks of the agent. */
    public static int crowd(Perception observer, Player agent) {
        int n = 0;
        for (Perception.Seen s : observer.visible()) {
            if (s.entity != agent && isHostileTo(s.entity, agent) && gap(agent, s.entity) <= 6.0) {
                n++;
            }
        }
        return Math.max(1, n);
    }

    /** Read the live attack attribute, including Weakness and other modifiers, not the item's nominal damage. */
    public static boolean weaknessDisarmed(Player agent) {
        if (!agent.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS)
                || agent.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) > 0.0) return false;
        return Equipment.bestWeaponSlot(agent) < 0
                && Equipment.rangedSlot(agent) < 0 && !Equipment.offhandRanged(agent)
                && Equipment.usableSlot(agent, Equipment::isSpecialWeapon) < 0
                && !Specials.available(agent, 0) && !Specials.available(agent, 1);
    }

    public static int combatMask(Player agent) {
        int mask = CombatAction.ALL;
        if (weaknessDisarmed(agent)) {
            mask &= ~(CombatAction.ATTACK.bit() | CombatAction.CRIT_ATTACK.bit() | CombatAction.SPRINT_ATTACK.bit());
        }
        if (!Equipment.hasShield(agent)) {
            mask &= ~CombatAction.BLOCK.bit();
        }
        if (Equipment.rangedSlot(agent) < 0 && !Equipment.offhandRanged(agent)) {
            mask &= ~CombatAction.SHOOT.bit();
        }
        if (Equipment.usableSlot(agent, x -> true) < 0) {
            mask &= ~CombatAction.USE_ITEM.bit();
        }
        if (!Specials.available(agent, 0)) {
            mask &= ~CombatAction.SPECIAL.bit();
        }
        if (!Specials.available(agent, 1)) {
            mask &= ~CombatAction.SPECIAL2.bit();
        }
        int launcher = Equipment.rangedSlot(agent);
        if (launcher >= 0 && Equipment.isLauncher(agent.getInventory().getItem(launcher)) && Equipment.canFire(agent, agent.getInventory().getItem(launcher))
                && Equipment.bestWeaponSlot(agent) < 0) {
            mask &= ~(CombatAction.ATTACK.bit() | CombatAction.CRIT_ATTACK.bit() | CombatAction.SPRINT_ATTACK.bit()); // a bow and nothing else: no beating with it - shoot, or step back
        }
        boolean blocked=agent instanceof com.rlclones.clone.ClonePlayer c&&c.controller().perch().blocked(agent.level().getGameTime());
        if (!Config.get(Config.ALLOW_BLOCK_PLACING, true) || Equipment.pillarBlockSlot(agent) < 0 || !agent.onGround() || blocked||!PillarSpace.clear(agent,1.25)) {
            mask &= ~CombatAction.PILLAR.bit();
        }
        return mask;
    }

    // ------------------------------------------------------------------ strategy

    public static List<Perception.Seen> threats(Perception observer, Player agent, long now, double radius) {
        List<Perception.Seen> cached = observer.cachedThreats(agent, now, radius);
        if (cached != null) {
            return cached; // asked several times a tick: worked out once
        }
        List<Perception.Seen> out = computeThreats(observer, agent, now, radius);
        observer.cacheThreats(agent, now, radius, out);
        return out;
    }

    private static List<Perception.Seen> computeThreats(Perception observer, Player agent, long now, double radius) {
        List<Perception.Seen> out = new ArrayList<>();
        // (players are foes only in a battle royale or when there are teams)
        for (Perception.Seen s : com.rlclones.clone.ClonePlayer.playersFight() ? observer.remembered() : observer.rememberedOthers()) {
            // (the cheap checks first: in a crowd nearly everything remembered is a friend or far away)
            if (now - s.lastSeen > 60 || s.entity == agent || s.pos.distanceTo(agent.position()) > radius) {
                continue;
            }
            if (isHostileTo(s.entity, agent) && s.alive()
                    && !(agent instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && (c.controller().unreachable(s.entity, now)||c.controller().ignoreBlockedSound(s,now)))) {
                out.add(s);
            }
        }
        return out;
    }

    /** What to expect of a kind of mob not met before (a modded one...): its attack and health, read off the mob itself. */
    public static double priorDps(Entity e) {
        if (!(e instanceof LivingEntity le)) {
            return 2.0;
        }
        double atk = le.getAttributes().hasAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)
                ? le.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) : 2.0;
        return Math.max(2.0, atk) * Math.max(1.0, Math.min(3.0, le.getMaxHealth() / 40.0));
    }

    public static int threatLevel(Perception observer, Player agent, Brain brain, long now) {
        List<Perception.Seen> threats = threats(observer, agent, now, 24);
        if (threats.isEmpty()) {
            return 0;
        }
        double danger = 0;
        for (Perception.Seen s : threats) {
            EnemyKnowledge k = brain.knowledgeIfPresent(s.typeId);
            double dps = k != null ? k.dps() : priorDps(s.entity);
            if (k != null && k.agentsKilled > 0) {
                dps *= 1 + Math.min(2, k.agentsKilled); // it has killed one of us before: all the more care
            }
            double g = gap(agent, s.entity);
            danger += dps / Math.max(1.0, g / 4.0);
            if (isWindingUp(s.entity) && g < 5 && k != null && k.isExplosive()) {
                danger += 6;
            }
        }
        float hpFrac = agent.getHealth() / Math.max(1f, agent.getMaxHealth());
        double capacity = (Equipment.attackDamage(agent.getMainHandItem()) + agent.getArmorValue() / 4.0) * (0.5 + hpFrac);
        if (threats.size() >= 4 || danger > capacity * 2.0 || hpFrac <= 0.35f) {
            return 2;
        }
        return 1;
    }

    public static boolean hasFood(Player agent) {
        if (Equipment.foodScore(agent, agent.getOffhandItem()) > 0 && !Equipment.keepForFurnace(agent, agent.getOffhandItem()) /* (soak: set about eating raw salmon it would not eat, 100000 ticks long) */) {
            return true; // at the ready in the off hand
        }
        for (ItemStack s : agent.getInventory().items) {
            if (Equipment.foodScore(agent, s) > 0 && !Equipment.keepForFurnace(agent, s) || s.is(net.minecraft.world.item.Items.CAKE)) {
                return true;
            }
        }
        return cakeNearby(agent, 5) != null || Equipment.bestFoodSlot(agent) >= 0; // (rotten flesh, for who needs it: never counted, they starved with it in the bag)
    }

    /** A cake standing within {@code r} blocks. */
    public static net.minecraft.core.BlockPos cakeNearby(Player agent, int r) {
        return cakeNearby(agent.level(), agent.blockPosition(), r);
    }

    private static final java.util.function.Predicate<net.minecraft.world.level.block.state.BlockState> CAKE =
            state -> state.getBlock() instanceof net.minecraft.world.level.block.CakeBlock;

    /** Keep the original traversal and live block checks; only skip sections whose palette excludes cakes. */
    public static BlockPos cakeNearby(net.minecraft.world.level.Level level, BlockPos feet, int r) {
        BlockPos min = feet.offset(-r, -1, -r);
        BlockPos max = feet.offset(r, 1, r);
        // Limit the prefilter to normal server scans; preserve unusual callers and client behaviour.
        var sections = level instanceof net.minecraft.server.level.ServerLevel && r >= 3 && r <= 16
                ? new com.rlclones.ai.util.SectionPresence(level, min, max, CAKE) : null;
        if (sections != null && sections.none()) {
            return null;
        }
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            if ((sections == null || sections.mayContain(p)) && CAKE.test(level.getBlockState(p))) {
                return p.immutable();
            }
        }
        return null;
    }

    /** In lava or at the brink of it: what lies there is left (soak: three times back in for a piece of raw iron, on fire, to death). */
    public static boolean byLava(Entity item) {
        BlockPos p = item.blockPosition();
        for (BlockPos q : new BlockPos[]{p, p.below(), p.north(), p.south(), p.west(), p.east()}) {
            if (item.level().getFluidState(q).is(net.minecraft.tags.FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    /** Nearest thing to pick up: dropped items, and thrown tridents / arrows that can be collected. */
    public static Entity nearestItem(Perception observer, Player agent, long now, double radius) {
        Entity best = null;
        double bestD = radius;
        for (Perception.Seen s : observer.rememberedOthers()) {
            boolean pickable = s.entity instanceof ItemEntity item ? !item.hasPickUpDelay() && !ItemAid.giftForOther(item, agent) : Perception.isRetrievable(s.entity);
            if (pickable && !s.entity.isRemoved() && now - s.lastSeen <= 100 && !byLava(s.entity)) {
                Entity item = s.entity;
                double d = s.pos.distanceTo(agent.position());
                if (d < bestD) {
                    bestD = d;
                    best = item;
                }
            }
        }
        return best;
    }

    public static Perception.Seen nearestAlly(Perception observer, Player agent, Player observerSelf, long now, double radius) {
        Perception.Seen best = null;
        double bestD = radius;
        for (Perception.Seen s : observer.remembered()) {
            if (s.entity == agent || now - s.lastSeen > 100) {
                continue;
            }
            double d = s.pos.distanceTo(agent.position());
            if (d < bestD && isAllyOf(s.entity, agent)) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    /** Two or fewer grown animals of this kind seen within 16 blocks of it (fish excepted): killing one ends the herd. */
    private static boolean lastPair(Perception observer, Perception.Seen prey, long now, int keep) {
        if (prey.entity instanceof net.minecraft.world.entity.animal.AbstractFish) {
            return false;
        }
        int n = 0;
        for (Perception.Seen o : observer.rememberedOthers()) {
            if (o.entity.getType() == prey.entity.getType() && o.entity.isAlive() && !(o.entity instanceof Mob m && m.isBaby())
                    && now - o.lastSeen <= 200 && o.pos.distanceTo(prey.pos) < 16) {
                n++;
            }
        }
        return n <= keep;
    }

    /** A herd is worth sparing only when we could breed it: chickens (seeds are everywhere), else two of what the kind eats are in the bag. */
    private static boolean canBreed(Player agent, Entity prey) {
        if (!(prey instanceof net.minecraft.world.entity.animal.Animal a)) {
            return true;
        }
        if (a instanceof net.minecraft.world.entity.animal.Chicken) {
            return true;
        }
        int n = 0;
        for (net.minecraft.world.item.ItemStack st : agent.getInventory().items) {
            n += a.isFood(st) ? st.getCount() : 0;
        }
        return n >= 2;
    }

    public static Perception.Seen nearestAnimal(Perception observer, Player agent, long now, double radius) {
        Perception.Seen best = null;
        double bestD = radius;
        for (Perception.Seen s : observer.rememberedOthers()) {
            if (!isFoodAnimal(s.entity) || now - s.lastSeen > 60) {
                continue;
            }
            if (s.entity.getType() == EntityType.CHICKEN && agent.getFoodData().getFoodLevel() > 10) {
                continue; // (a chicken is worth little meat and lays eggs: not hunted unless hungry)
            }
            if (agent instanceof com.rlclones.clone.ClonePlayer c && c.controller() != null && (c.controller().preyGivenUp(s.entity, now) || c.controller().animals().keepAlive(s.entity))) {
                continue; // future livestock: we have their food in plenty and mean to pen them
            }
            if (canBreed(agent, s.entity) && lastPair(observer, s, now, agent.getFoodData().getFoodLevel() > 10 ? 4 : 2) && agent.getFoodData().getFoodLevel() > 4) {
                continue; // the last two (four, when not hungry) of a wild herd stay to breed (unless we are starving)
            }
            double d = s.pos.distanceTo(agent.position());
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    /** Existence only: stop at the first qualifying remembered log/stone. Target selection is unchanged. */
    public static boolean hasKnownResource(Perception observer, Player agent, Perception.BlockKind kind, double radius) {
        if ((kind != Perception.BlockKind.LOG && kind != Perception.BlockKind.STONE) || !Double.isFinite(radius)
                || !Double.isFinite(radius * radius) || !Double.isFinite(agent.getX())
                || !Double.isFinite(agent.getY()) || !Double.isFinite(agent.getZ())) {
            return nearestBlock(observer, agent, kind, radius) != null;
        }
        if (!Config.get(Config.ALLOW_BLOCK_BREAKING, true) && kind == Perception.BlockKind.LOG) return false;
        double limit = radius * radius;
        for (BlockPos p : observer.knownBlocks(kind)) {
            double d = p.distToCenterSqr(agent.position());
            if (kind == Perception.BlockKind.STONE && p.getY() < agent.getBlockY()) d += 64;
            if (d < limit) return true;
        }
        return false;
    }

    public static BlockPos nearestBlock(Perception observer, Player agent, Perception.BlockKind kind, double radius) {
        return nearestBlock(observer, agent, kind, radius, p -> true);
    }

    public static BlockPos nearestBlock(Perception observer, Player agent, Perception.BlockKind kind, double radius,
                                        java.util.function.Predicate<BlockPos> allowed) {
        BlockPos best = null;
        double bestD = radius * radius;
        boolean breaking = Config.get(Config.ALLOW_BLOCK_BREAKING, true);
        if (!breaking && (kind == Perception.BlockKind.LOG || kind == Perception.BlockKind.ORE)) {
            return null;
        }
        for (BlockPos p : observer.knownBlocks(kind)) {
            double d = p.distToCenterSqr(agent.position());
            if (kind == Perception.BlockKind.STONE && p.getY() < agent.getBlockY()) {
                d += 64; // rock at eye level before digging into the ground under us
            }
            if (d >= bestD || !allowed.test(p)) {
                continue;
            }
            if (kind == Perception.BlockKind.ORE && !Equipment.canHarvest(agent, agent.level().getBlockState(p))
                    && !(agent instanceof com.rlclones.clone.ClonePlayer cp && cp.controller() != null && !cp.controller().toolBlocked()
                    && new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_PICKAXE).isCorrectToolForDrops(agent.level().getBlockState(p)))) {
                continue; // (a clone goes for what its next pickaxe will take: it makes that pickaxe first)
            }
            bestD = d;
            best = p;
        }
        return best;
    }

    public static boolean isDark(Player agent) {
        return agent.level().getMaxLocalRawBrightness(agent.blockPosition()) < 7;
    }

    /** Query reuse is scoped to one synchronous state/mask evaluation. No cross-tick or cross-observer cache. */
    private static final class StrategyQueries {
        final Perception observer;
        final Player agent;
        final long now;
        Boolean food, items, logs, ores, animals;
        StrategyQueries(Perception observer, Player agent, long now) {
            this.observer=observer; this.agent=agent; this.now=now;
        }
        boolean food() { if(food==null) food=hasFood(agent); return food; }
        boolean items() { if(items==null) items=nearestItem(observer,agent,now,16)!=null; return items; }
        boolean logs() { if(logs==null) logs=hasKnownResource(observer,agent,Perception.BlockKind.LOG,32); return logs; }
        boolean ores() { if(ores==null) ores=nearestBlock(observer,agent,Perception.BlockKind.ORE,24)!=null; return ores; }
        boolean animals() { if(animals==null) animals=nearestAnimal(observer,agent,now,24)!=null; return animals; }
    }

    public record StrategyDecision(int state, int mask) {}
    public static StrategyDecision strategyDecision(Perception observer, Player agent, Player observerSelf, Brain brain, long now) {
        StrategyQueries queries = new StrategyQueries(observer,agent,now);
        int state = strategyState(observer,agent,observerSelf,brain,now,queries);
        int mask = strategyMask(observer,agent,observerSelf,now,queries);
        return new StrategyDecision(state,mask);
    }

    /**
     * @param observerSelf the observing clone; when describing another agent the observer itself counts as an ally
     */
    public static int strategyState(Perception observer, Player agent, Player observerSelf, Brain brain, long now) {
        return strategyState(observer,agent,observerSelf,brain,now,new StrategyQueries(observer,agent,now));
    }

    private static int strategyState(Perception observer, Player agent, Player observerSelf, Brain brain, long now, StrategyQueries queries) {
        float hpFrac = agent.getHealth() / Math.max(1f, agent.getMaxHealth());
        int hp = hpFrac <= 0.35f ? 0 : hpFrac <= 0.7f ? 1 : 2;
        int foodLevel = agent.getFoodData().getFoodLevel();
        int food = foodLevel <= 6 ? 0 : foodLevel <= 16 ? 1 : 2;
        int threat = threatLevel(observer, agent, brain, now);
        boolean items = queries.items();
        boolean resource = queries.logs() || queries.ores();
        boolean ally = observerSelf != agent && observerSelf.distanceTo(agent) < 48
                || nearestAlly(observer, agent, observerSelf, now, 48) != null;
        boolean animals = queries.animals();
        return StrategyState.encode(hp, food, threat, queries.food(), items, resource, ally, isDark(agent), Equipment.isArmed(agent), animals);
    }

    public static int strategyMask(Perception observer, Player agent, Player observerSelf, long now) {
        return strategyMask(observer,agent,observerSelf,now,new StrategyQueries(observer,agent,now));
    }

    private static int strategyMask(Perception observer, Player agent, Player observerSelf, long now, StrategyQueries queries) {
        int mask = Option.EXPLORE.bit() | Option.REST.bit();
        if (!threats(observer, agent, now, 24).isEmpty()) {
            mask |= Option.FIGHT.bit() | Option.FLEE.bit();
        }
        if (queries.food() && agent.getFoodData().getFoodLevel() < 20) {
            mask |= Option.EAT.bit();
        }
        if (queries.items()) {
            mask |= Option.COLLECT.bit();
        }
        Perception.Seen ally = nearestAlly(observer, agent, observerSelf, now, 64);
        if (ally != null && ally.pos.distanceTo(agent.position()) > 5) {
            mask |= Option.FOLLOW.bit();
        }
        if (queries.logs()) {
            mask |= Option.GATHER_WOOD.bit();
        }
        if (queries.ores()) {
            mask |= Option.MINE.bit();
        }
        if (queries.animals()) {
            mask |= Option.HUNT.bit();
        }
        // never while swimming: a crafting table cannot be put on water
        boolean craft = agent.onGround() && !agent.isInWater() && (agent instanceof com.rlclones.clone.ClonePlayer c ? c.controller().crafting().hasWork(agent == observerSelf ? 0 : 40)
                : agent instanceof ServerPlayer sp && Crafting.plan(sp) != null);
        if (craft) {
            mask |= Option.CRAFT.bit();
        }
        if (agent instanceof com.rlclones.clone.ClonePlayer c) {
            mask |= agent == observerSelf ? c.controller().extraOptions(now) : c.controller().extraOptionsSeen(now);
            if (com.rlclones.clone.CloneManager.coward()) {
                mask &= ~Option.FIGHT.bit(); // /rlclone coward: run and hide, never fight
                if ((mask & Option.FLEE.bit()) != 0 && !threats(observer, agent, now, 16).isEmpty()) {
                    mask &= Option.FLEE.bit() | Option.EAT.bit(); // an enemy close by: nothing but getting away
                }
            }
        }
        boolean foes = (mask & Option.FLEE.bit()) != 0;
        if (!com.rlclones.clone.CloneManager.fleeAllowed()) {
            mask &= ~Option.FLEE.bit(); // /rlclone flee off: no running away
        }
        if (foes) {
            // enemies about: fight, flee or get on with work - never stand around resting or trail after a friend
            mask &= ~(Option.REST.bit() | Option.FOLLOW.bit());
        }
        return mask;
    }
}
