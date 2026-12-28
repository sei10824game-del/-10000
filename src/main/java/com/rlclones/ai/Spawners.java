package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A monster spawner in a cave: torches go on and round it (monsters will not spawn in the light), and if it keeps on spawning in spite of
 * them (blazes, say, do not mind the light) it is broken with a pickaxe. Only an armed clone in good health goes up to one, and only when nothing is
 * after it; the spawners dealt with are remembered for everyone (a hundred clones do not torch the same cage a hundred times).
 * A cage whose monsters are wearing us down is broken at once, in the middle of the fight if need be, by one while the others hold them off: soon when
 * there are no torches, late when there are some.
 * ponytail: one look round every 80 ticks within 12 blocks, in the open only for one in plain view; no map of the dungeon, no fighting the cage's mobs on purpose (the
 * fight option does that when they come); add a ranking if cages with many spawners matter.
 */
public final class Spawners {
    private enum Stage {IDLE, APPROACH, TORCH, WATCH, BREAK}

    /** Spawners already torched or broken (positions), whoever did it. */
    private static final Set<Long> HANDLED = new HashSet<>();

    private final ClonePlayer self;
    private final Motor motor;
    private Stage stage = Stage.IDLE;
    private BlockPos spawner;
    private int ticks;
    private long watchUntil;
    private long cooldownUntil;
    /** Torches put on spawners / spawners broken (tests, soak). */
    public int torches;
    public int broken;
    public String debug = "";

    public Spawners(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    /** Another world (or test): forget which spawners were dealt with. */
    public static void forgetAll() {
        HANDLED.clear();
        TROUBLE.clear();
    }

    // ------------------------------------------------------------------ a cage that wears us down

    /** What the monsters of a cage have cost us (hit points), and when last. */
    private static final class Trouble {
        float cost;
        long last;
    }

    private static final Map<GlobalPos, Trouble> TROUBLE = new LinkedHashMap<>();
    /** So much, within a minute of quiet, is too much: with no torch at hand / with one (it could still be lit up instead). */
    private static final float WORN = 12, WORN_THOUGH_TORCHES = 40;
    private boolean amid;

    /** One of us was hurt: laid at the door of the cage near by that turns out this kind (it is to be seen in it). Blazes excepted: their rods are wanted. */
    static void hurt(ClonePlayer victim, Entity attacker, long now, float amount) {
        if (amount <= 0 || attacker.getType() == EntityType.BLAZE) {
            return;
        }
        for (SpawnerBlockEntity cage : cages(victim.serverLevel(), attacker.blockPosition(), 16)) {
            if (cage.saveWithoutMetadata().toString().contains('"' + Perception.typeId(attacker) + '"')) { // (what is in the cage now, or may come next)
                Trouble t = TROUBLE.computeIfAbsent(GlobalPos.of(victim.level().dimension(), cage.getBlockPos().immutable()), k -> new Trouble());
                t.cost = now - t.last > 1200 || now < t.last ? amount : t.cost + amount;
                t.last = now;
            }
        }
    }

    private static List<SpawnerBlockEntity> cages(ServerLevel level, BlockPos round, int within) {
        List<SpawnerBlockEntity> out = new ArrayList<>();
        for (int cx = round.getX() - within >> 4; cx <= round.getX() + within >> 4; cx++) {
            for (int cz = round.getZ() - within >> 4; cz <= round.getZ() + within >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    for (var e : chunk.getBlockEntities().values()) {
                        if (e instanceof SpawnerBlockEntity s && s.getBlockPos().closerThan(round, within)) {
                            out.add(s);
                        }
                    }
                }
            }
        }
        return out;
    }

    /** The nearest cage that is to go, if nobody is at it already. */
    @javax.annotation.Nullable
    private BlockPos bad(long now) {
        if (TROUBLE.isEmpty() || now < cooldownUntil || !Config.get(Config.ALLOW_BLOCK_BREAKING, true) || self.getHealth() < self.getMaxHealth() * 0.5f) {
            return null;
        }
        TROUBLE.entrySet().removeIf(e -> now - e.getValue().last > 1200 || now < e.getValue().last);
        float worn = slotOf(Items.TORCH) >= 0 ? WORN_THOUGH_TORCHES : WORN;
        BlockPos best = null;
        for (var e : TROUBLE.entrySet()) {
            BlockPos p = e.getKey().pos();
            if (e.getValue().cost >= worn && e.getKey().dimension() == level().dimension() && p.closerThan(self.blockPosition(), 24)
                    && level().getBlockEntity(p) instanceof SpawnerBlockEntity && !BlockClaims.takenByOther(level(), p, self.getUUID(), now)
                    && (best == null || p.distSqr(self.blockPosition()) < best.distSqr(self.blockPosition()))) {
                best = p;
            }
        }
        return best;
    }

    private boolean takesOnBad(long now) {
        if ((now + self.getId()) % 20 != 0) {
            return false;
        }
        BlockPos p = bad(now);
        if (p == null || !BlockClaims.claim(level(), p, self.getUUID(), now)) {
            return false;
        }
        spawner = p;
        stage = Stage.BREAK;
        amid = true;
        ticks = 0;
        debug = "wears us down: broken";
        return true;
    }

    /** In a fight: true while on the way to such a cage or breaking it. One that is right at us is fought first, unless the cage is within arm's reach. */
    public boolean underFire(@javax.annotation.Nullable Entity foe, long now) {
        if (foe != null && (now + self.getId()) % 20 == 0) {
            hurt(self, foe, now, 0.2f); // (no end to them is wearing too: a minute's fighting counts as much as half a life)
        }
        if (!(amid && stage == Stage.BREAK) && !takesOnBad(now)) {
            return false;
        }
        boolean there = self.getEyePosition().distanceTo(Vec3.atCenterOf(spawner)) <= Motor.BLOCK_REACH - 0.5 && Equipment.bestToolSlot(self, level().getBlockState(spawner)) >= 0
                && self.getHealth() >= self.getMaxHealth() * 0.4f;
        if (!there && level().getEntitiesOfClass(Mob.class, self.getBoundingBox().inflate(2.5), m -> m.getTarget() == self && m.isAlive()).size() > 0) {
            ticks++;
            return false;
        }
        return tick(now, true);
    }

    private boolean sees(BlockPos p) {
        var hit = level().clip(new ClipContext(self.getEyePosition(), Vec3.atCenterOf(p), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
        return hit.getBlockPos().equals(p);
    }

    private void leave(long until) {
        if (amid) {
            BlockClaims.release(level(), spawner, self.getUUID());
        }
        amid = false;
        stage = Stage.IDLE;
        cooldownUntil = until;
    }

    private ServerLevel level() {
        return self.serverLevel();
    }

    private int slotOf(Item item) {
        for (int i = 0; i < self.getInventory().items.size(); i++) {
            if (self.getInventory().items.get(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    /** A weapon in the hand or in the bag (the torch in the hand while torching is not a reason to give up). */
    private boolean armed() {
        int w = Equipment.bestWeaponSlot(self);
        return Equipment.isArmed(self) || w >= 0 && Equipment.attackDamage(self.getInventory().items.get(w)) >= 2.5; // (any sword: a wooden one is 2.5)
    }

    private boolean fit() {
        return Config.get(Config.ALLOW_BLOCK_PLACING, true) && armed() && self.getHealth() >= self.getMaxHealth() * 0.7f
                && self.getFoodData().getFoodLevel() >= 10 && slotOf(Items.TORCH) >= 0;
    }

    /** Blazes come out of this one: where the rods are from, so nobody lights it or digs it away (four hunts of six ended with the cage broken by a hunter). */
    static boolean ofBlazes(@javax.annotation.Nullable net.minecraft.world.level.block.entity.BlockEntity e) {
        return e instanceof SpawnerBlockEntity s && s.saveWithoutMetadata().getCompound("SpawnData").getCompound("entity").getString("id").equals("minecraft:blaze");
    }

    @javax.annotation.Nullable
    private BlockPos find() {
        BlockPos c = self.blockPosition();
        boolean open = level().canSeeSky(c); // (then only one in plain view: not down through the ground to a dungeon below)
        for (SpawnerBlockEntity s : cages(level(), c, 17)) {
            BlockPos p = s.getBlockPos();
            if (Math.abs(p.getX() - c.getX()) <= 12 && Math.abs(p.getZ() - c.getZ()) <= 12 && Math.abs(p.getY() - c.getY()) <= 5
                    && level().getBlockState(p).is(Blocks.SPAWNER) && !HANDLED.contains(p.asLong()) && (!open || sees(p)) && !ofBlazes(s)) {
                return p.immutable();
            }
        }
        return null;
    }

    /** The monsters that came out of it lately and are about it (a spawn counts as young: they have not lived long). */
    private int youngMobsAround() {
        int n = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(spawner).inflate(5), x -> x instanceof Monster && x.isAlive() && x.tickCount < 400)) {
            n++;
        }
        return n;
    }

    /** True while busy with a spawner (the caller leaves the clone to it). */
    public boolean tick(long now, boolean threatened) {
        if (stage == Stage.IDLE && !takesOnBad(now)) {
            if (now < cooldownUntil || threatened || (now + self.getId()) % 80 != 0) {
                return false;
            }
            if (!fit()) {
                debug = "not fit (armed " + armed() + " hand " + self.getMainHandItem() + "=" + Equipment.attackDamage(self.getMainHandItem()) + " best " + Equipment.bestWeaponSlot(self) + " hp " + self.getHealth() + " food " + self.getFoodData().getFoodLevel() + " torch " + slotOf(Items.TORCH) + ")";
                return false;
            }
            spawner = find();
            if (spawner == null) {
                debug = "none found (sky " + level().canSeeSky(self.blockPosition()) + ")";
                return false;
            }
            stage = Stage.APPROACH;
            ticks = 0;
            debug = "going to the spawner at " + spawner.toShortString();
        }
        if (!(level().getBlockEntity(spawner) instanceof SpawnerBlockEntity)) {
            TROUBLE.remove(GlobalPos.of(level().dimension(), spawner));
            leave(0); // gone (someone broke it)
            return false;
        }
        if (threatened && !amid || ++ticks > 900 || !fit() && stage != Stage.BREAK || amid && !BlockClaims.claim(level(), spawner, self.getUUID(), now)) {
            debug += " (gave up: " + (threatened ? "threat" : "time/fitness") + ")";
            leave(now + (amid ? 600 : 2400));
            return false;
        }
        Vec3 c = Vec3.atCenterOf(spawner);
        switch (stage) {
            case APPROACH -> {
                if (self.getEyePosition().distanceTo(c) > 3.5) {
                    motor.navigate(c, 2.5, false);
                    if (motor.stuckCount() > 6) {
                        stage = Stage.IDLE;
                        cooldownUntil = now + 2400;
                        return false;
                    }
                    return true;
                }
                stage = Stage.TORCH;
            }
            case TORCH -> {
                motor.stop();
                int slot = slotOf(Items.TORCH);
                if (slot < 0 || ticks % 6 != 0) {
                    return true;
                }
                Equipment.select(self, slot);
                boolean placed = false;
                for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                    BlockPos cell = spawner.relative(d);
                    if (level().getBlockState(cell).isAir() && motor.placeBlockAt(cell)) {
                        torches++;
                        placed = true;
                        break;
                    }
                }
                if (!placed && ticks > 60 || torches >= 4 && level().getBrightness(LightLayer.BLOCK, spawner.above()) >= 8) {
                    stage = Stage.WATCH;
                    watchUntil = now + 240;
                }
                return true;
            }
            case WATCH -> {
                // a little way back: what comes out in spite of the light? (spawns younger than 20 s about the cage)
                if (self.getEyePosition().distanceTo(c) < 5) {
                    motor.navigate(c.add(0, 0, 6), 1.0, false);
                }
                if (now < watchUntil) {
                    return true;
                }
                if (youngMobsAround() >= 2 && slotOf(Items.TORCH) >= 0) {
                    debug = "still spawning in the light: broken";
                    stage = Stage.BREAK;
                    ticks = 0;
                } else {
                    HANDLED.add(spawner.asLong());
                    stage = Stage.IDLE;
                    cooldownUntil = now + 1200;
                    return false;
                }
            }
            case BREAK -> {
                if (Equipment.bestToolSlot(self, level().getBlockState(spawner)) < 0 && !amid) { // (one that must go: with bare hands, if it takes half a minute)
                    HANDLED.add(spawner.asLong());
                    stage = Stage.IDLE;
                    return false;
                }
                if (self.getEyePosition().distanceTo(c) > Motor.BLOCK_REACH - 0.5 || amid && !sees(spawner)) {
                    motor.navigate(c, amid ? 1.0 : 2.0, amid);
                    if (amid && motor.stuckCount() > 6) {
                        leave(now + 600); // no way in for us: another one may know better
                        return false;
                    }
                    return true;
                }
                motor.stop();
                Equipment.select(self, Equipment.bestToolSlot(self, level().getBlockState(spawner)));
                if (motor.mine(spawner)) {
                    broken++;
                    HANDLED.add(spawner.asLong());
                    TROUBLE.remove(GlobalPos.of(level().dimension(), spawner));
                    leave(0);
                    return false;
                }
                return true;
            }
            default -> {
            }
        }
        return true;
    }
}
