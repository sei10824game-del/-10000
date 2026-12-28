package com.rlclones.gametest;

import com.rlclones.RLClones;
import com.rlclones.ai.strategy.Option;
import com.rlclones.clone.CloneManager;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * Hundreds of clones along the walls of a big pit of bedrock, a few strong enemies in the middle, running away switched off: how many of them fight, and
 * what a tick costs. Only with a line "arena" in soak.flag ("clones N" as in the other soak).
 */
@GameTestHolder("rlclones_crowd")
@PrefixGameTestTemplate(false)
public final class ArenaSoak {
    private static final int SIZE = 80, HIGH = 200, TICKS = 4000;

    private ArenaSoak() {
    }

    @GameTest(template = "arena", timeoutTicks = TICKS + 200, batch = "zarena", required = false)
    public static void soakArena(GameTestHelper h) {
        if (CloneGameTests.soakLine("arena") == null) {
            h.succeed();
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos low = h.absolutePos(new BlockPos(0, HIGH, -SIZE - 40));
        for (BlockPos p : BlockPos.betweenClosed(low, low.offset(SIZE, 12, SIZE))) {
            boolean shell = p.getY() == low.getY() || p.getX() == low.getX() || p.getZ() == low.getZ() || p.getX() == low.getX() + SIZE || p.getZ() == low.getZ() + SIZE;
            level.setBlock(p, (shell ? Blocks.BEDROCK : Blocks.AIR).defaultBlockState(), 2);
        }
        level.getServer().getPlayerList().setViewDistance(10);
        level.getServer().getPlayerList().setSimulationDistance(10);
        CloneManager manager = CloneManager.get(level.getServer());
        manager.setFleeAllowed(false);
        manager.setLinked(CloneGameTests.soakLine("linked") != null);
        List<ClonePlayer> clones = new ArrayList<>();
        int n = CloneGameTests.soakClones();
        for (int i = 0; i < n; i++) {
            double along = (i / 4 + 0.5) * (SIZE - 6) / (n / 4.0) + 3, off = 2.5 + i % 3;
            Vec3 at = Vec3.atLowerCornerOf(low).add(switch (i % 4) {
                case 0 -> new Vec3(along, 1, off);
                case 1 -> new Vec3(along, 1, SIZE - off);
                case 2 -> new Vec3(off, 1, along);
                default -> new Vec3(SIZE - off, 1, along);
            });
            ClonePlayer c = manager.summon(null, level, at, i * 60f);
            if (c == null) {
                continue;
            }
            c.getInventory().add(new ItemStack(i % 2 == 0 ? Items.IRON_SWORD : Items.STONE_SWORD));
            c.getInventory().add(new ItemStack(Items.BREAD, 8));
            c.setAiEnabled(true);
            clones.add(c);
        }
        List<Mob> foes = new ArrayList<>();
        h.runAfterDelay(100, () -> {
            for (int i = 0; i < 6; i++) {
                Mob m = (CloneGameTests.soakLine("mixed") == null ? EntityType.RAVAGER : List.of(EntityType.RAVAGER, EntityType.VINDICATOR, EntityType.WITHER_SKELETON, EntityType.EVOKER, EntityType.PIGLIN_BRUTE, EntityType.WARDEN).get(i)).create(level);
                m.moveTo(low.getX() + SIZE / 2.0 - 10 + 10 * (i % 3), low.getY() + 1, low.getZ() + SIZE / 2.0 - 5 + 10 * (i / 3), 0, 0);
                m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
                m.setHealth(1000);
                m.setPersistenceRequired();
                level.addFreshEntity(m);
                foes.add(m);
            }
        });
        SoakProbe probe = new SoakProbe();
        com.rlclones.ai.Prof.reset();
        com.rlclones.ai.Prof.on = CloneGameTests.soakLine("prof") != null;
        java.util.Map<String, Integer> roles = new java.util.TreeMap<>(); // clone ticks spent on each part of the pack's fight
        java.util.Map<String, Integer> hits = new java.util.TreeMap<>(); // in which part they were hurt
        java.util.Map<ClonePlayer, Float> health = new java.util.HashMap<>();
        java.util.Map<ClonePlayer, String> role = new java.util.HashMap<>();
        int[] tick = {0};
        h.onEachTick(() -> {
            probe.tick(++tick[0], clones.size());
            clones.stream().filter(ClonePlayer::isAlive).forEach(c -> roles.merge(c.controller().option() == Option.FIGHT ? c.controller().pack().debug : "-" + c.controller().option(), 1, Integer::sum));
            for (ClonePlayer c : clones) {
                float was = health.getOrDefault(c, 20f);
                if (c.getHealth() < was - 3) {
                    Mob by = foes.stream().filter(Mob::isAlive).min(java.util.Comparator.comparingDouble(m -> com.rlclones.ai.Senses.gap(c, m))).orElse(null);
                    hits.merge(role.getOrDefault(c, "") + (by == null ? "" : by.getTarget() == c ? " (its target" + (com.rlclones.ai.Senses.gap(c, by) < 1 ? ", close)" : ")") : " (not its target)"), 1, Integer::sum);
                }
                health.put(c, c.getHealth());
                role.put(c, c.controller().pack().debug);
            }
            if (tick[0] % 400 == 0) {
                RLClones.LOGGER.info("ROLES t={} {}", tick[0], roles);
                RLClones.LOGGER.info("HITS t={} {}", tick[0], hits);
                roles.clear();
            }
            if (tick[0] % 100 == 0 && !foes.isEmpty()) {
                long alive = clones.stream().filter(ClonePlayer::isAlive).count();
                long fight = clones.stream().filter(c -> c.isAlive() && c.controller().option() == Option.FIGHT).count();
                long near = clones.stream().filter(c -> c.isAlive() && foes.stream().anyMatch(f -> f.distanceTo(c) < 16)).count();
                
                double dealt = foes.stream().mapToDouble(f -> 1000 - f.getHealth()).sum();
                RLClones.LOGGER.info("ARENA t={} alive={} fighting={} within16={} dealt={} blows={} vain={} foes={}", tick[0], alive, fight, near, (int) dealt, com.rlclones.ai.Motor.blows, com.rlclones.ai.Motor.vainBlows,
                        foes.stream().filter(Mob::isAlive).count());
            }
        });
        h.runAtTickTime(TICKS, () -> {
            com.rlclones.ai.Prof.on = false;
            RLClones.LOGGER.info("ARENA-PROF {}", com.rlclones.ai.Prof.report());
            foes.forEach(Mob::discard);
            manager.setFleeAllowed(true);
            manager.removeAll();
            h.succeed();
        });
    }
}
