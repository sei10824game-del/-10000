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
}
