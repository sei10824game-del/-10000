package com.rlclones.gametest;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static com.rlclones.gametest.CloneGameTests.finish;

/** Pushed about by running water, or hopping at a step: it gets on with it. */
@GameTestHolder("rlclones_ground")
@PrefixGameTestTemplate(false)
public final class FlowTests {
    private FlowTests() {
    }

    /** A closed room of bedrock with a floor of stone at y=1; x 1..13, z 4..10, up to y=6. */
    private static void room(GameTestHelper h) {
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 0, 3), new BlockPos(14, 7, 11))) {
            boolean shell = p.getX() == 0 || p.getX() == 14 || p.getZ() == 3 || p.getZ() == 11 || p.getY() == 0 || p.getY() == 7;
            h.setBlock(p, shell ? Blocks.BEDROCK : p.getY() == 1 ? Blocks.STONE : Blocks.AIR);
        }
    }

    /** (Afloat it took a minute and more: every hop of the swimmer was carried off, five times slower at digging besides.) */
    private static void mines(GameTestHelper h, double x, double y, double z, BlockPos... ores) {
        for (BlockPos o : ores) {
            h.setBlock(o, Blocks.COAL_ORE);
        }
        ClonePlayer[] who = {null};
        h.runAfterDelay(60, () -> { // (the water has run by then)
            ClonePlayer c = CloneGameTests.clone(h, x, z, 0f, false);
            Vec3 at = h.absoluteVec(new Vec3(x, y, z));
            c.teleportTo(at.x, at.y, at.z);
            c.getInventory().clearContent();
            c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
            for (BlockPos o : ores) {
                CloneGameTests.seen(h, c, o);
            }
            c.controller().forcedOption = CloneGameTests.opt("MINE");
            c.setAiEnabled(true);
            who[0] = c;
        });
        h.succeedWhen(() -> {
            int left = 0;
            for (BlockPos o : ores) {
                left += h.getBlockState(o).is(Blocks.COAL_ORE) ? 1 : 0;
            }
            h.assertTrue(who[0] != null && left == 0, "the ores are mined, left " + left);
            finish(h, who[0]);
        });
    }

    @GameTest(template = "arena", timeoutTicks = 360, batch = "flow")
    public static void minesBesideAStream(GameTestHelper h) {
        room(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 4; z <= 10; z++) {
                if (z != 7) {
                    h.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
                    h.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
                }
            }
        }
        h.setBlock(new BlockPos(12, 2, 7), Blocks.WATER);
        mines(h, 8.5, 2, 7.5, new BlockPos(8, 2, 8), new BlockPos(8, 3, 8));
    }

    @GameTest(template = "arena", timeoutTicks = 360, batch = "flow")
    public static void minesAgainstAStream(GameTestHelper h) {
        room(h);
        for (int z = 6; z <= 8; z++) {
            h.setBlock(new BlockPos(11, 2, z), Blocks.WATER);
            h.setBlock(new BlockPos(12, 2, z), Blocks.STONE);
            h.setBlock(new BlockPos(12, 3, z), Blocks.STONE);
        }
        mines(h, 8.5, 2, 7.5, new BlockPos(12, 2, 7), new BlockPos(12, 3, 7));
    }

    @GameTest(template = "arena", timeoutTicks = 360, batch = "flow")
    public static void minesUnderAWaterfall(GameTestHelper h) {
        room(h);
        h.setBlock(new BlockPos(9, 5, 7), Blocks.WATER);
        for (int z = 5; z <= 9; z++) {
            h.setBlock(new BlockPos(10, 2, z), Blocks.STONE);
            h.setBlock(new BlockPos(10, 3, z), Blocks.STONE);
            h.setBlock(new BlockPos(10, 4, z), Blocks.STONE);
            h.setBlock(new BlockPos(10, 5, z), Blocks.STONE);
        }
        mines(h, 8.5, 2, 7.5, new BlockPos(10, 2, 7), new BlockPos(10, 3, 7), new BlockPos(10, 3, 8));
    }

    @GameTest(template = "arena", timeoutTicks = 360, batch = "flow")
    public static void minesInADeepStream(GameTestHelper h) {
        room(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 4; z <= 10; z++) {
                if (z != 7) {
                    for (int y = 2; y <= 4; y++) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        h.setBlock(new BlockPos(12, 3, 7), Blocks.WATER);
        h.setBlock(new BlockPos(11, 2, 7), Blocks.STONE);
        h.setBlock(new BlockPos(10, 2, 7), Blocks.STONE);
        mines(h, 8.5, 2, 7.5, new BlockPos(8, 2, 8), new BlockPos(8, 3, 8), new BlockPos(7, 2, 8));
    }

    /** Aground in a boat, and with other things to do than to walk: it gets out (it sat there for good, looking straight ahead). */
    private static void leavesTheBoat(GameTestHelper h, String option) {
        room(h);
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        var boat = h.spawn(net.minecraft.world.entity.EntityType.BOAT, new BlockPos(7, 2, 7));
        h.assertTrue(c.startRiding(boat, true), "in the boat");
        c.controller().forcedOption = CloneGameTests.opt(option);
        c.setAiEnabled(true);
        h.runAtTickTime(200, () -> {
            h.assertTrue(!c.isPassenger(), "still in the boat after ten seconds: " + c.controller().option() + " " + c.controller().motor().boating().state());
            finish(h, c);
            h.succeed();
        });
    }

    @GameTest(template = "arena", timeoutTicks = 260, batch = "flow")
    public static void leavesTheBoatToDigStairs(GameTestHelper h) {
        leavesTheBoat(h, "STAIRS");
    }

    @GameTest(template = "arena", timeoutTicks = 260, batch = "flow")
    public static void leavesTheBoatToRest(GameTestHelper h) {
        leavesTheBoat(h, "REST");
    }

    @GameTest(template = "arena", timeoutTicks = 260, batch = "flow")
    public static void leavesTheBoatToCraft(GameTestHelper h) {
        leavesTheBoat(h, "CRAFT");
    }

    @GameTest(template = "arena", timeoutTicks = 260, batch = "flow")
    public static void leavesTheBoatToQuarry(GameTestHelper h) {
        leavesTheBoat(h, "QUARRY");
    }

    /** In a gap one block high (the stream washes one in there), flat on the belly, a torch in the face: it digs itself free and stands. */
    @GameTest(template = "arena", timeoutTicks = 260, batch = "flow")
    public static void standsUpInALowGap(GameTestHelper h) {
        room(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(1, 2, 4), new BlockPos(13, 4, 10))) {
            h.setBlock(p, p.getY() == 2 && p.getZ() == 7 && p.getX() >= 6 && p.getX() <= 8 ? Blocks.AIR : Blocks.STONE);
        }
        h.setBlock(new BlockPos(7, 2, 7), Blocks.TORCH);
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        c.setPose(net.minecraft.world.entity.Pose.SWIMMING);
        Vec3 at = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        h.runAtTickTime(5, () -> {
            h.assertTrue(c.getPose() == net.minecraft.world.entity.Pose.SWIMMING, "flat on the belly: " + c.getPose());
            c.setAiEnabled(true);
        });
        h.runAtTickTime(200, () -> {
            h.assertTrue(c.getPose() == net.minecraft.world.entity.Pose.STANDING, "on its feet: " + c.getPose() + " " + c.controller().option() + " " + h.relativeVec(c.position()) + " " + c.controller().motor().mineDebug());
            finish(h, c);
            h.succeed();
        });
    }

    /** A step up, and a mind that walks only while the feet are on the ground: the hop is carried through all the same. */
    @GameTest(template = "arena", timeoutTicks = 120, batch = "flow")
    public static void getsUpAStepWithoutAThoughtInTheAir(GameTestHelper h) {
        room(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(9, 2, 4), new BlockPos(13, 2, 10))) {
            h.setBlock(p, Blocks.STONE);
        }
        ClonePlayer c = CloneGameTests.clone(h, 8.69, 7.5, -90f, false);
        Vec3 goal = h.absoluteVec(new Vec3(11.5, 3, 7.5));
        h.onEachTick(() -> {
            if (c.onGround()) {
                c.controller().motor().navigate(goal, 0.5, false);
            }
            c.controller().motor().tick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(h.relativeVec(c.position()).x > 10, "up the step: " + h.relativeVec(c.position()));
            finish(h, c);
        });
    }

    /** At the bottom of a shaft with a torch where the first block of the pillar goes: it is taken out, and up it goes. */
    @GameTest(template = "arena", timeoutTicks = 500, batch = "flow")
    public static void pillarsUpFromATorch(GameTestHelper h) {
        room(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(5, 1, 5), new BlockPos(9, 4, 9))) {
            h.setBlock(p, p.getX() == 7 && p.getZ() == 7 && p.getY() > 1 ? Blocks.AIR : Blocks.BEDROCK);
        }
        h.setBlock(new BlockPos(7, 2, 7), Blocks.TORCH);
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.COBBLESTONE, 16));
        Vec3 at = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(h.relativeVec(c.position()).y > 3.9, "out of the shaft: " + h.relativeVec(c.position()) + " " + c.controller().escapeWhy);
            finish(h, c);
        });
    }

    /** At the foot of a wall two high with the goal beyond it: hopping is no headway, however long it goes on. */
    @GameTest(template = "arena", timeoutTicks = 200, batch = "flow")
    public static void hoppingAtAWallIsNoHeadway(GameTestHelper h) {
        room(h);
        for (int z = 4; z <= 10; z++) {
            for (int y = 2; y <= 3; y++) {
                h.setBlock(new BlockPos(9, y, z), Blocks.BEDROCK);
            }
        }
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, -90f, false);
        Vec3 goal = h.absoluteVec(new Vec3(12.5, 2, 7.5));
        h.onEachTick(() -> {
            c.controller().motor().navigate(goal, 1.0, false);
            c.controller().motor().tick();
        });
        h.runAtTickTime(180, () -> {
            h.assertTrue(c.controller().motor().stuckCount() >= 4, "stuck, and knows it: " + c.controller().motor().debug());
            finish(h, c);
            h.succeed();
        });
    }

    /** No way to the goal: not searched for over and over from the same spot; but once the wall is open, gone through soon. */
    @GameTest(template = "arena", timeoutTicks = 500, batch = "vainway")
    public static void asksSeldomForAWayThatIsNotThere(GameTestHelper h) {
        room(h);
        for (int z = 0; z <= 14; z++) {
            for (int y = 2; y <= 6; y++) {
                h.setBlock(new BlockPos(9, y, z), Blocks.BEDROCK);
            }
        }
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, -90f, false);
        Vec3 goal = h.absoluteVec(new Vec3(12.5, 2, 7.5));
        int[] before = {0};
        h.onEachTick(() -> {
            c.controller().motor().navigate(goal, 1.0, false);
            c.controller().motor().tick();
        });
        h.runAtTickTime(40, () -> before[0] = com.rlclones.ai.Motor.pathsComputed);
        h.runAtTickTime(240, () -> {
            int asked = com.rlclones.ai.Motor.pathsComputed - before[0];
            h.assertTrue(asked <= 8, "searches in ten seconds: " + asked);
            h.setBlock(new BlockPos(9, 2, 5), Blocks.AIR);
            h.setBlock(new BlockPos(9, 3, 5), Blocks.AIR);
            h.runAfterDelay(140, () -> {
                h.assertTrue(c.position().distanceTo(goal) < 2.5, "through the opening: " + h.relativeVec(c.position()) + " " + c.controller().motor().debug());
                finish(h, c);
                h.succeed();
            });
        });
    }

    /** Webs fill a passage: with a sword cut through, three of them in a few seconds. Wading through them took ten. */
    @GameTest(template = "arena", timeoutTicks = 400, batch = "webs1")
    public static void cutsItsWayThroughWebs(GameTestHelper h) {
        ClonePlayer c = webs(h, true);
        c.getInventory().add(new ItemStack(Items.STONE_SWORD));
        Vec3 goal = h.absoluteVec(new Vec3(12.5, 2, 7.5));
        h.onEachTick(() -> {
            if (!c.controller().webReflex(h.getLevel().getGameTime())) {
                c.controller().motor().navigate(goal, 1.0, false);
            }
            c.controller().motor().tick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.position().distanceTo(goal) < 1.6, "through the webs: " + h.relativeVec(c.position()) + " cut " + c.controller().websCut + " " + c.controller().motor().debug());
            h.assertTrue(h.getTick() < 150 && c.controller().websCut >= 2, "quickly: " + h.getTick() + " ticks, cut " + c.controller().websCut);
            finish(h, c);
        });
    }

    /** Webs in the straight way, but room beside them: round them, never caught. */
    @GameTest(template = "arena", timeoutTicks = 400, batch = "webs2")
    public static void walksRoundWebs(GameTestHelper h) {
        ClonePlayer c = webs(h, false);
        Vec3 goal = h.absoluteVec(new Vec3(12.5, 2, 7.5));
        boolean[] caught = {false};
        h.onEachTick(() -> {
            caught[0] |= c.caught();
            c.controller().motor().navigate(goal, 1.0, false);
            c.controller().motor().tick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.position().distanceTo(goal) < 1.6, "there: " + h.relativeVec(c.position()) + " " + c.controller().motor().debug());
            h.assertTrue(!caught[0], "without touching one");
            finish(h, c);
        });
    }

    /** With bare hands and no way round: on through it, slowly, and not to and fro. */
    @GameTest(template = "arena", timeoutTicks = 700, batch = "webs3")
    public static void wadesThroughWebsWithBareHands(GameTestHelper h) {
        ClonePlayer c = webs(h, true);
        Vec3 goal = h.absoluteVec(new Vec3(12.5, 2, 7.5));
        h.onEachTick(() -> {
            if (!c.controller().webReflex(h.getLevel().getGameTime())) {
                c.controller().motor().navigate(goal, 1.0, false);
            }
            c.controller().motor().tick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.position().distanceTo(goal) < 1.6, "through the webs: " + h.relativeVec(c.position()) + " " + c.controller().motor().debug());
            com.rlclones.RLClones.LOGGER.info("WEBS by hand t{}", h.getTick());
            finish(h, c);
        });
    }

    private static ClonePlayer webs(GameTestHelper h, boolean passage) {
        room(h);
        for (int x = 7; x <= 9; x++) {
            for (int z = 1; z <= 13; z++) {
                for (int y = 2; y <= 4; y++) {
                    boolean way = z == 7;
                    if (way && y < 4) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.COBWEB);
                    } else if (passage) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.BEDROCK);
                    }
                }
            }
        }
        return CloneGameTests.clone(h, 4.5, 7.5, -90f, false);
    }
}
