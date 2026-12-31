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

    /** Where another mob may come up is worked out the short way: the same answers as by the game's own rule, chunk for chunk. */
    @GameTest(template = "arena", timeoutTicks = 40, batch = "mobcap")
    public static void roomForMobsIsAsTheGameCountsIt(GameTestHelper h) {
        java.util.List<ClonePlayer> all = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ClonePlayer c = CloneGameTests.clone(h, 3.5 + i * 2, 7.5, 0f, false);
            c.setPos(c.getX() + i * 90, c.getY() + 40, c.getZ() + i * 40);
            all.add(c);
        }
        h.runAfterDelay(2, () -> {
            var map = h.getLevel().getChunkSource().chunkMap;
            var random = net.minecraft.util.RandomSource.create(5);
            var counted = new net.minecraft.world.level.LocalMobCapCalculator(map);
            var counts = new java.util.HashMap<net.minecraft.server.level.ServerPlayer, int[]>();
            var middle = h.absolutePos(BlockPos.ZERO);
            int yes = 0;
            int no = 0;
            for (int round = 0; round < 6; round++) {
                for (int i = 0; i < 60; i++) {
                    var kind = random.nextInt(3) == 0 ? net.minecraft.world.entity.MobCategory.CREATURE : net.minecraft.world.entity.MobCategory.MONSTER;
                    var where = all.get(random.nextInt(4) * random.nextInt(2)).chunkPosition(); // (most of them round the first)
                    counted.addMob(where, kind);
                    map.getPlayersCloseForSpawning(where).forEach(p -> counts.computeIfAbsent(p, q -> new int[8])[kind.ordinal()]++);
                }
                for (int x = -14; x <= 26; x++) {
                    for (int z = -14; z <= 18; z++) {
                        var at = new net.minecraft.world.level.ChunkPos((middle.getX() >> 4) + x, (middle.getZ() >> 4) + z);
                        for (var kind : java.util.List.of(net.minecraft.world.entity.MobCategory.MONSTER, net.minecraft.world.entity.MobCategory.CREATURE)) {
                            boolean want = map.getPlayersCloseForSpawning(at).stream().anyMatch(p -> !counts.containsKey(p) || counts.get(p)[kind.ordinal()] < kind.getMaxInstancesPerChunk());
                            h.assertTrue(counted.canSpawn(kind, at) == want, "round " + round + " " + kind + " at " + at + ": " + !want + ", by the game's rule " + want);
                            if (want) {
                                yes++;
                            } else if (!map.getPlayersCloseForSpawning(at).isEmpty()) {
                                no++;
                            }
                        }
                    }
                }
            }
            h.assertTrue(yes > 20 && no > 5, "both answers came up: " + yes + " / " + no);
            finish(h, all.toArray(ClonePlayer[]::new));
            h.succeed();
        });
    }

    /** Who is in a box: the short way and the long way name the same ones in the same order (round x, y and z of zero too, where the order turns). */
    @GameTest(template = "arena", timeoutTicks = 60, batch = "lookup")
    public static void findsTheSameEntitiesTheShortWay(GameTestHelper h) {
        var storage = new net.minecraft.world.level.entity.EntitySectionStorage<net.minecraft.world.entity.Entity>(net.minecraft.world.entity.Entity.class, key -> net.minecraft.world.level.entity.Visibility.TICKING);
        var random = net.minecraft.util.RandomSource.create(7);
        for (int i = 0; i < 3000; i++) {
            var e = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(h.getLevel());
            int wide = i % 2 == 0 ? 90 : 900;
            e.setPos((random.nextDouble() - 0.5) * wide, (random.nextDouble() - 0.4) * 120, (random.nextDouble() - 0.5) * wide);
            storage.getOrCreateSection(net.minecraft.core.SectionPos.asLong(e.blockPosition())).add(e);
        }
        int found = 0;
        for (int i = 0; i < 4000; i++) {
            double x = (random.nextDouble() - 0.5) * (i % 2 == 0 ? 40 : 900);
            double y = (random.nextDouble() - 0.4) * 120;
            double z = (random.nextDouble() - 0.5) * (i % 2 == 0 ? 40 : 900);
            var box = new net.minecraft.world.phys.AABB(x, y, z, x + random.nextDouble() * 30, y + random.nextDouble() * 20, z + random.nextDouble() * 30);
            var got = new java.util.ArrayList<net.minecraft.world.entity.Entity>();
            storage.getEntities(box, e -> {
                got.add(e);
                return net.minecraft.util.AbortableIterationConsumer.Continuation.CONTINUE;
            });
            // the long way: all sections in the order of their numbers
            var want = new java.util.ArrayList<net.minecraft.world.entity.Entity>();
            for (int sx = net.minecraft.core.SectionPos.posToSectionCoord(box.minX - 2); sx <= net.minecraft.core.SectionPos.posToSectionCoord(box.maxX + 2); sx++) {
                int at = sx;
                storage.getAllChunksWithExistingSections().longStream().filter(k -> net.minecraft.world.level.ChunkPos.getX(k) == at)
                        .flatMap(storage::getExistingSectionPositionsInChunk).sorted().forEach(k ->
                        storage.getSection(k).getEntities().filter(e -> e.getBoundingBox().intersects(box)).forEach(want::add));
            }
            h.assertTrue(got.equals(want), "box " + box + ": " + got.size() + " / " + want.size());
            found += want.size();
        }
        h.assertTrue(found > 1000, "something was there to be found: " + found);
        h.succeed();
    }

    /** At the corner of a high platform, the goal beyond it: neither the swing left over when it stops nor "shut in" takes it over the edge. */
    @GameTest(template = "arena", timeoutTicks = 400, batch = "brink")
    public static void staysOnTheCornerOfAPlatform(GameTestHelper h) {
        for (int x = 2; x <= 7; x++) {
            for (int z = 2; z <= 7; z++) {
                h.setBlock(new BlockPos(x, 9, z), Blocks.STONE);
            }
        }
        ClonePlayer c = CloneGameTests.clone(h, 5.5, 5.5, -45f, false);
        c.moveTo(h.absoluteVec(new Vec3(5.5, 10, 5.5)));
        Vec3 beyond = h.absoluteVec(new Vec3(13, 10, 13));
        int[] corner = {0};
        h.onEachTick(() -> {
            if (h.getTick() >= 295) {
                return; // (the arena is cleared at the end)
            }
            if (h.getTick() % 40 < 30) {
                c.controller().motor().moveToward(beyond);
            }
            c.controller().motor().tick();
            Vec3 at = h.relativeVec(c.position());
            if (at.x > 8.05 && at.z > 8.05) {
                corner[0]++;
                h.assertTrue(!c.controller().escape().isTrapped(), "not shut in: " + at);
            }
            h.assertTrue(at.y > 9.5, "it fell off at tick " + h.getTick() + ": " + at);
        });
        h.runAfterDelay(300, () -> {
            h.assertTrue(corner[0] > 20, "it was out on the corner: " + corner[0]);
            finish(h, c);
            h.succeed();
        });
    }

    /** With the server behind, a beast nobody is near lives on one tick in four; somebody comes by, or it is hurt: on every tick at once. */
    @GameTest(template = "arena", timeoutTicks = 200, batch = "faroff")
    public static void whatNobodyIsNearLivesSlowly(GameTestHelper h) {
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        BlockPos high = h.absolutePos(new BlockPos(7, 0, 7)).atY(220);
        for (BlockPos p : BlockPos.betweenClosed(high.offset(-2, -1, -2), high.offset(2, -1, 2))) {
            h.getLevel().setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        }
        for (BlockPos p : BlockPos.betweenClosed(high.offset(-1, 0, -1), high.offset(1, 0, 1))) {
            if (!p.equals(high)) {
                h.getLevel().setBlockAndUpdate(p, Blocks.OAK_FENCE.defaultBlockState());
            }
        }
        var cow = net.minecraft.world.entity.EntityType.COW.create(h.getLevel());
        cow.moveTo(Vec3.atBottomCenterOf(high));
        h.getLevel().addFreshEntity(cow);
        int before = com.rlclones.clone.CloneManager.pace();
        int[] lived = new int[4];
        h.runAfterDelay(20, () -> {
            com.rlclones.clone.CloneManager.setPace(4);
            lived[0] = cow.tickCount;
        });
        h.runAfterDelay(60, () -> {
            lived[1] = cow.tickCount;
            c.moveTo(Vec3.atBottomCenterOf(high.offset(2, 0, 2)));
        });
        h.runAfterDelay(80, () -> lived[2] = cow.tickCount);
        h.runAfterDelay(120, () -> {
            lived[3] = cow.tickCount;
            com.rlclones.clone.CloneManager.setPace(before);
            cow.discard();
            for (BlockPos p : BlockPos.betweenClosed(high.offset(-2, -1, -2), high.offset(2, 0, 2))) {
                h.getLevel().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
            h.assertTrue(lived[1] - lived[0] >= 8 && lived[1] - lived[0] <= 14, "alone it lived " + (lived[1] - lived[0]) + " of 40 ticks");
            h.assertTrue(lived[3] - lived[2] == 40, "with company " + (lived[3] - lived[2]) + " of 40");
            finish(h, c);
            h.succeed();
        });
    }

    /** What grows is drawn as ever: a section that knows its cells hears of a crop planted later, and after a while of ticks it has grown. */
    @GameTest(template = "arena", timeoutTicks = 100)
    public static void whatIsPlantedLaterGrowsToo(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos soil = h.absolutePos(new BlockPos(3, 6, 3));
        var chunk = level.getChunkAt(soil);
        var section = chunk.getSection(chunk.getSectionIndex(soil.getY() + 1));
        var cells = (com.rlclones.ai.util.TickingCells) section;
        for (int i = 0; i < com.rlclones.ai.util.TickingCells.LOOKED_THROUGH_AFTER; i++) {
            cells.rlclones$mayTick(0, 0, 0);
        }
        int x = soil.getX() & 15;
        int y = soil.getY() + 1 & 15;
        int z = soil.getZ() & 15;
        h.assertTrue(!cells.rlclones$mayTick(x, y, z), "nothing grows here yet");
        level.setBlockAndUpdate(soil, net.minecraft.world.level.block.Blocks.SOUL_SAND.defaultBlockState());
        level.setBlockAndUpdate(soil.above(), net.minecraft.world.level.block.Blocks.NETHER_WART.defaultBlockState());
        level.setBlockAndUpdate(soil.above(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 4096; i++) {
            var state = section.getBlockState(i & 15, i >> 8, i >> 4 & 15);
            h.assertTrue(cells.rlclones$mayTick(i & 15, i >> 8, i >> 4 & 15) == (state.isRandomlyTicking() || state.getFluidState().isRandomlyTicking()), "wrong about " + state);
        }
        h.runAfterDelay(1, () -> {
            for (int i = 0; i < 4000 /* (400 left one run in twenty without: 30 random ticks, one in ten of them grows it) */ && level.getBlockState(soil.above()).getValue(net.minecraft.world.level.block.NetherWartBlock.AGE) == 0; i++) {
                level.tickChunk(chunk, 300);
            }
            h.assertTrue(level.getBlockState(soil.above()).getOptionalValue(net.minecraft.world.level.block.NetherWartBlock.AGE).orElse(0) > 0, "it never grew");
            h.succeed();
        });
    }

    /** In a crowd what lies on the ground only grows older on most ticks: as old as ever, and it still falls when its block goes and is carried by water. */
    @GameTest(template = "arena", timeoutTicks = 200, batch = "itemrest")
    public static void whatLiesOnTheGroundGrowsOldAndStillFalls(GameTestHelper h) {
        var level = h.getLevel();
        for (int i = 0; i < 24; i++) {
            CloneGameTests.clone(h, 1.5 + i % 6, 1.5 + i / 6, 0f, false);
        }
        BlockPos high = h.absolutePos(new BlockPos(7, 0, 7)).atY(220);
        for (BlockPos p : BlockPos.betweenClosed(high.offset(-3, -4, -3), high.offset(3, -1, 3))) {
            level.setBlockAndUpdate(p, p.getY() == high.getY() - 4 || p.getY() == high.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            level.setBlockAndUpdate(high.offset(-2, 0, -2).relative(d), Blocks.STONE.defaultBlockState()); // (a basin: the water stays, and the item in it)
        }
        var falls = new net.minecraft.world.entity.item.ItemEntity(level, high.getX() + 2.5, high.getY(), high.getZ() + 2.5, new ItemStack(Items.DIRT), 0, 0, 0);
        var floats = new net.minecraft.world.entity.item.ItemEntity(level, high.getX() - 1.5, high.getY(), high.getZ() - 1.5, new ItemStack(Items.STICK), 0, 0, 0);
        falls.setPickUpDelay(60);
        level.addFreshEntity(falls);
        level.addFreshEntity(floats);
        h.runAfterDelay(50, () -> {
            h.assertTrue(falls.getAge() == falls.tickCount && falls.tickCount >= 49, "age " + falls.getAge() + " after " + falls.tickCount);
            h.assertTrue(falls.hasPickUpDelay() && falls.onGround(), "lies there");
            level.setBlockAndUpdate(high.offset(2, -1, 2), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(high.offset(-2, 0, -2), Blocks.WATER.defaultBlockState());
        });
        h.runAfterDelay(75, () -> {
            h.assertTrue(!falls.hasPickUpDelay(), "can be picked up by now");
            h.assertTrue(falls.getY() < high.getY() - 1, "still hangs at " + falls.getY());
            h.assertTrue(level.getFluidState(floats.blockPosition()).is(net.minecraft.tags.FluidTags.WATER) /* (it bobs: "in water" is not said while it is up) */ && floats.getY() > high.getY() + 0.05, "the water does not lift it: " + floats.getY());
            falls.discard();
            floats.discard();
            level.setBlockAndUpdate(high.offset(-2, 0, -2), Blocks.AIR.defaultBlockState());
            h.succeed();
        });
    }
}
