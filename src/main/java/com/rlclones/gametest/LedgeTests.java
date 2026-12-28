package com.rlclones.gametest;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static com.rlclones.gametest.CloneGameTests.finish;

/** A crowd at the foot of a drop: hit from above first, gone down to together or not at all. */
@GameTestHolder("rlclones_ground")
@PrefixGameTestTemplate(false)
public final class LedgeTests {
    private static final int LEDGE = 5; // feet up there; the pit's floor is at 2

    private LedgeTests() {
    }

    private static List<Zombie> pit(GameTestHelper h, int zombies, int x, boolean still) {
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 3), new BlockPos(14, 9, 11))) {
            boolean shell = p.getX() == 0 || p.getX() == 14 || p.getZ() == 3 || p.getZ() == 11 || p.getY() == 1 || p.getY() == 9;
            h.setBlock(p, shell ? Blocks.BEDROCK : p.getX() <= 5 && p.getY() < LEDGE ? Blocks.BEDROCK : Blocks.AIR);
        }
        List<Zombie> all = new ArrayList<>();
        for (int i = 0; i < zombies; i++) {
            Zombie z = h.spawn(EntityType.ZOMBIE, new BlockPos(x, 2, 5 + 2 * i));
            z.setPersistenceRequired();
            z.setBaby(false);
            z.setNoAi(still);
            all.add(z);
        }
        return all;
    }

    private static ClonePlayer fighter(GameTestHelper h, double z) {
        ClonePlayer c = CloneGameTests.clone(h, 2.5, z, -90f, false);
        Vec3 at = h.absoluteVec(new Vec3(2.5, LEDGE, z));
        c.teleportTo(at.x, at.y, at.z);
        c.getInventory().add(new ItemStack(Items.IRON_SWORD));
        c.getInventory().add(new ItemStack(Items.COOKED_BEEF, 8));
        c.setAiEnabled(true);
        return c;
    }

    private static boolean down(GameTestHelper h, ClonePlayer c) {
        return c.getY() < h.absolutePos(new BlockPos(2, LEDGE, 7)).getY() - 1.2;
    }

    /** Alone over three of them: they are hit from the edge, where they cannot hit back; down only once one at most is left. */
    @GameTest(template = "arena", timeoutTicks = 2400, batch = "ledge")
    public static void hitsTheCrowdFromTheLedge(GameTestHelper h) {
        List<Zombie> crowd = pit(h, 3, 9, false);
        ClonePlayer c = fighter(h, 7.5);
        h.onEachTick(() -> {
            long left = crowd.stream().filter(Zombie::isAlive).count();
            if (left > 1 && c.isAlive() && down(h, c)) {
                h.fail("went down alone to " + left + " (hp " + c.getHealth() + ")");
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && crowd.stream().noneMatch(Zombie::isAlive), "all dead and we are not (" + c.isAlive() + ", " + c.getHealth() + ", left "
                    + crowd.stream().filter(Zombie::isAlive).map(z -> z.getHealth() + " at " + h.relativePos(z.blockPosition()).toShortString()).toList() + ", " + c.controller().option() + " " + c.controller().ledge().debug + ")");
            h.assertTrue(c.getHealth() >= 14, "hardly touched (" + c.getHealth() + ")");
            finish(h, c);
        });
    }

    /** Out of the sword's reach: whoever comes first waits up there for the others, and they go down together. */
    @GameTest(template = "arena", timeoutTicks = 1200, batch = "ledge")
    public static void goesDownTogether(GameTestHelper h) {
        List<Zombie> crowd = pit(h, 3, 11, true);
        List<ClonePlayer> all = new ArrayList<>();
        List<Long> at = new ArrayList<>(java.util.Arrays.asList(null, null, null));
        for (int i = 0; i < 3; i++) {
            double z = 5.5 + 2 * i;
            h.runAfterDelay(1 + 120L * i, () -> all.add(fighter(h, z)));
        }
        h.onEachTick(() -> {
            for (int i = 0; i < all.size(); i++) {
                if (at.get(i) == null && down(h, all.get(i))) {
                    at.set(i, h.getTick());
                    h.assertTrue(all.size() == 3, "number " + (i + 1) + " went down with only " + all.size() + " up there, tick " + h.getTick());
                }
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(at.stream().allMatch(java.util.Objects::nonNull), "all three are down: " + at + " " + all.stream().map(c -> c.controller().option() + " " + c.controller().ledge().debug).toList());
            long first = at.stream().mapToLong(t -> t).min().orElse(0), last = at.stream().mapToLong(t -> t).max().orElse(0);
            h.assertTrue(last - first <= 60, "together: " + at);
            finish(h, all.toArray(new ClonePlayer[0]));
        });
    }

    /** Five blocks up the sword does not reach them: down through our own floor until it does, not into the middle of them. */
    @GameTest(template = "arena", timeoutTicks = 2400, batch = "ledge")
    public static void digsDownWithinReachOfThem(GameTestHelper h) {
        List<Zombie> crowd = pit(h, 3, 9, false);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 3), new BlockPos(14, 11, 11))) {
            boolean shell = p.getX() == 0 || p.getX() == 14 || p.getZ() == 3 || p.getZ() == 11 || p.getY() == 1 || p.getY() == 11;
            h.setBlock(p, shell ? Blocks.BEDROCK : p.getX() <= 5 && p.getY() < 7 ? Blocks.STONE : Blocks.AIR);
        }
        ClonePlayer c = fighter(h, 7.5);
        Vec3 up = h.absoluteVec(new Vec3(4.5, 7, 7.5));
        c.teleportTo(up.x, up.y, up.z);
        c.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        double floor = h.absoluteVec(new Vec3(0, 2, 0)).y;
        java.util.ArrayDeque<String> trail = new java.util.ArrayDeque<>();
        h.onEachTick(() -> {
            if (h.getTick() % 5 == 0) {
                trail.add(String.format("%.1f %s/%s %s", c.getY() - floor, c.controller().option(), c.controller().action(), c.controller().ledge().debug));
                if (trail.size() > 24) {
                    trail.remove();
                }
            }
            long left = crowd.stream().filter(Zombie::isAlive).count();
            if (left > 1 && c.isAlive() && c.getY() < floor + 1.5) {
                h.fail("among them, " + left + " left (hp " + c.getHealth() + ") " + trail);
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && crowd.stream().noneMatch(Zombie::isAlive), "all dead and we are not (" + c.isAlive() + ", " + c.getHealth() + " at " + (c.getY() - floor) + ", left "
                    + crowd.stream().filter(Zombie::isAlive).map(z -> z.getHealth() + " at " + z.position().subtract(c.position())).toList() + ", " + c.controller().option() + " " + c.controller().ledge().debug + ")");
            finish(h, c);
        });
    }

    /** On the flat, an iron sword against three: back out of their reach while the sword is not ready, and in again (without that it had half its health left on the average, now four fifths). */
    @GameTest(template = "arena", timeoutTicks = 1600, batch = "ledge")
    public static void keepsThreeOfThemAtArmsLength(GameTestHelper h) {
        List<Zombie> crowd = pit(h, 3, 11, false);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(1, 2, 4), new BlockPos(5, 8, 10))) {
            h.setBlock(p, Blocks.AIR);
        }
        ClonePlayer c = fighter(h, 7.5);
        Vec3 at = h.absoluteVec(new Vec3(3.5, 2, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE)); // (with nothing on one in twenty is unlucky in so small a room)
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && crowd.stream().noneMatch(Zombie::isAlive), "all dead and we are not (" + c.getHealth() + ")");
            h.assertTrue(c.controller().stepsBack + c.controller().fleeBlows > 0 || c.getHealth() >= 14, "kept them off, or hardly touched (" + c.getHealth() + ")");
            finish(h, c);
        });
    }

    private static void land(GameTestHelper h, boolean loaded) {
        BlockPos at = h.absolutePos(new BlockPos(7, 2, 7));
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -7; cz <= 0; cz++) {
                h.getLevel().setChunkForced((at.getX() >> 4) + cx, (at.getZ() >> 4) + cz, true);
            }
        }
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 220, -80), new BlockPos(14, 220, -4))) { // a long floor up in the air (round the arenas is rock)
            h.setBlock(p, loaded ? Blocks.STONE : Blocks.AIR);
        }
        if (!loaded) {
            for (int cx = -2; cx <= 2; cx++) {
                for (int cz = -7; cz <= 0; cz++) {
                    h.getLevel().setChunkForced((at.getX() >> 4) + cx, (at.getZ() >> 4) + cz, false);
                }
            }
        }
    }

    /** A strong enemy hurting one of us sixty blocks off, in plain sight: gone to; a weak one that far away is left to those who are there. */
    private static void farFight(GameTestHelper h, EntityType<? extends net.minecraft.world.entity.Mob> kind, boolean goes) {
        ClonePlayer victim = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        ClonePlayer far = CloneGameTests.clone(h, 9.5, 7.5, 0f, false), second = CloneGameTests.clone(h, 5.5, 7.5, 0f, false), third = CloneGameTests.clone(h, 3.5, 7.5, 0f, false);
        Vec3 there = h.absoluteVec(new Vec3(7.5, 221, -12.5)), here = h.absoluteVec(new Vec3(7.5, 221, -72.5));
        land(h, true);
        victim.teleportTo(there.x, there.y, there.z);
        for (ClonePlayer c : List.of(far, second, third)) { // (such an enemy is met by three together)
            c.teleportTo(here.x + (c == second ? 2 : c == third ? -2 : 0), here.y, here.z);
            c.getInventory().add(new ItemStack(Items.IRON_SWORD));
        }
        net.minecraft.world.entity.Mob[] enemy = {null};
        h.runAfterDelay(20, () -> {
            enemy[0] = kind.create(h.getLevel());
            enemy[0].moveTo(there.x + 3, there.y, there.z, 0, 0);
            enemy[0].setNoAi(true);
            enemy[0].setInvulnerable(true);
            enemy[0].setPersistenceRequired();
            h.getLevel().addFreshEntity(enemy[0]);
            List.of(far, second, third).forEach(c -> {
                if (!goes) {
                    c.controller().forcedOption = CloneGameTests.opt("REST"); // (left to itself it goes for a walk, and comes by)
                }
                c.setAiEnabled(true);
            });
        });
        h.onEachTick(() -> {
            if (enemy[0] != null && h.getTick() % 20 == 0) {
                com.rlclones.ai.TeamDefense.attacked(victim, enemy[0], h.getLevel().getGameTime(), 1);
            }
        });
        Runnable tidy = () -> {
            enemy[0].discard();
            finish(h, victim, far, second, third);
            land(h, false);
        };
        if (goes) {
            h.succeedWhen(() -> {
                h.assertTrue(enemy[0] != null && List.of(far, second, third).stream().allMatch(c -> c.distanceTo(enemy[0]) < 8), "gone to the fight: " + (enemy[0] == null ? "" : far.distanceTo(enemy[0]) + " off, ") + far.controller().option() + "/" + far.controller().idleWhy + " battles " + far.controller().defense().battles + " at " + h.relativeVec(far.position()) + " victim " + h.relativeVec(victim.position()) + " " + far.controller().defense().debug + " " + far.controller().motor().debug());
                tidy.run();
            });
        } else {
            h.runAtTickTime(400, () -> {
                h.assertTrue(far.controller().defense().battles == 0, "left to the others " + far.distanceTo(enemy[0]) + " needs " + far.controller().defense().required(enemy[0]) + " " + far.controller().option());
                tidy.run();
                h.succeed();
            });
        }
    }

    @GameTest(template = "arena", timeoutTicks = 700, batch = "farfight1")
    public static void goesToAFightFarAway(GameTestHelper h) {
        farFight(h, EntityType.RAVAGER, true);
    }

    @GameTest(template = "arena", timeoutTicks = 500, batch = "farfight2")
    public static void leavesASmallFightFarAwayToTheOthers(GameTestHelper h) {
        farFight(h, EntityType.ZOMBIE, false);
    }
}
