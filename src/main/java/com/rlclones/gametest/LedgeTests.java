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
        StringBuilder trail = new StringBuilder();
        h.onEachTick(() -> {
            if (h.getTick() % 5 == 0 && trail.length() < 1500) {
                trail.append(c.controller().option()).append('/').append(c.controller().action()).append(String.format(" %.2f %s;", c.getAttackStrengthScale(0.5f), c.getMainHandItem()));
            }
        });
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE)); // (with nothing on one in twenty is unlucky in so small a room)
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && crowd.stream().noneMatch(Zombie::isAlive), "all dead and we are not (" + c.getHealth() + ")");
            h.assertTrue(c.controller().stepsBack > 0, "it stepped back out of their reach between the blows " + trail);
            finish(h, c);
        });
    }
}
