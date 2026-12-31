package com.rlclones.gametest;

import com.rlclones.ai.Trek;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static com.rlclones.gametest.CloneGameTests.finish;

/** The road past the diamonds: the Nether, the stronghold, the dragon (plan.md, last chapter). */
@GameTestHolder("rlclones_endgame")
@PrefixGameTestTemplate(false)
public final class EndgameTests {
    private static final String ARENA = "arena";

    private EndgameTests() {
    }

    /** A bedrock box from x 1..13, y 0..8, z 5..9 with a stone floor at y 1; the clone stands at (2, 2, 7). */
    private static ClonePlayer corridor(GameTestHelper h) {
        ClonePlayer c = CloneGameTests.clone(h, 2.5, 7.5, -90f, false);
        for (int x = 0; x <= 14; x++) {
            for (int z = 4; z <= 10; z++) {
                for (int y = 0; y <= 9; y++) {
                    boolean shell = x == 0 || x == 14 || z == 4 || z == 10 || y == 0 || y == 9;
                    h.setBlock(new BlockPos(x, y, z), shell ? Blocks.BEDROCK : y == 1 ? Blocks.STONE : Blocks.AIR);
                }
            }
        }
        c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        c.getInventory().add(new ItemStack(Items.COBBLESTONE, 24));
        return c;
    }

    private static void trek(GameTestHelper h, ClonePlayer c, BlockPos to, double near) {
        trek(h, c, to, near, c.getMaxHealth());
    }

    private static void trek(GameTestHelper h, ClonePlayer c, BlockPos to, double near, float health) {
        Trek trek = new Trek(c, c.controller().motor());
        BlockPos goal = h.absolutePos(to);
        var last = new Trek.Status[1];
        h.onEachTick(() -> {
            if (last[0] != Trek.Status.ARRIVED && c.isAlive()) {
                last[0] = trek.to(goal, near);
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && c.getHealth() >= health, "well enough (" + c.getHealth() + " of " + health + ")");
            h.assertTrue(last[0] == Trek.Status.ARRIVED, last[0] + " at " + h.relativePos(c.blockPosition()) + " " + trek.debug + " plans " + trek.plans + " steps " + trek.stepsDone);
            finish(h, c);
        });
    }

    /** Up a pillar of its own to a place in the air: there when it stands there, the last block under it (soak: leapt below the last step for thousands of ticks, "arrived" at the top of every leap). */
    @GameTest(template = ARENA, timeoutTicks = 300, batch = "endgame-trek")
    public static void theLastBlockOfItsPillar(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        BlockPos top = c.blockPosition().above(3);
        Trek trek = new Trek(c, c.controller().motor());
        h.onEachTick(() -> {
            trek.to(top, 0.5);
            c.controller().motor().tick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.onGround() && c.blockPosition().equals(top), "at " + (c.getY() - top.getY()) + " " + trek.state());
            finish(h, c);
        });
    }

    /** Through a wall it cannot walk round, then over a trench of lava with blocks of its own. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void digsThroughAWallAndBridgesLava(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 5; z <= 9; z++) {
            for (int y = 2; y <= 8; y++) {
                h.setBlock(new BlockPos(5, y, z), Blocks.STONE);
            }
            for (int x = 8; x <= 10; x++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.LAVA);
            }
        }
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Shut in by the wall of our own base, with no other way: through it. And one boat is never put away, a second is. */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-hut")
    public static void getsOutOfItsOwnBase(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 5; z <= 9; z++) {
            for (int y = 2; y <= 8; y++) {
                h.setBlock(new BlockPos(5, y, z), Blocks.COBBLESTONE);
            }
        }
        CloneGameTests.clearBases(h);
        com.rlclones.clone.Bases.get(h.getLevel().getServer()).addOwned(h.getLevel().dimension(), h.absolutePos(new BlockPos(3, 2, 7)), c);
        c.getInventory().setItem(20, new ItemStack(Items.OAK_BOAT));
        c.getInventory().setItem(21, new ItemStack(Items.OAK_BOAT));
        var spare = com.rlclones.ai.Storage.unneededSlots(c);
        h.assertTrue(!spare.contains(20) && spare.contains(21), "one boat of two is spare: " + spare);
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Lava inside the wall on the straight way: it digs where there is none. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void digsRoundLavaInTheWall(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 5; x <= 8; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 8; y++) {
                    h.setBlock(new BlockPos(x, y, z), (x == 6 || x == 7) && z >= 7 && z <= 8 && y <= 4 ? Blocks.LAVA : Blocks.STONE);
                }
            }
        }
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Up to a ledge six blocks above the floor with nothing to climb. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void buildsItsWayUpToALedge(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 5; z <= 9; z++) {
            h.setBlock(new BlockPos(12, 6, z), Blocks.OBSIDIAN);
            h.setBlock(new BlockPos(13, 6, z), Blocks.OBSIDIAN);
        }
        trek(h, c, new BlockPos(13, 7, 7), 1);
    }

    /** In the middle of three cells of lava, near the edge of its own: out on that side, not across the whole of it. */
    @GameTest(template = ARENA, timeoutTicks = 300, batch = "endgame-lavafall")
    public static void leavesLavaByTheNearBank(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 3; z <= 11; z++) {
            for (int x = 5; x <= 9; x++) {
                h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 1, z), x >= 6 && x <= 8 ? Blocks.LAVA : Blocks.STONE);
            }
        }
        Vec3 in = h.absoluteVec(new Vec3(7.85, 1.2, 7.5));
        c.teleportTo(in.x, in.y, in.z);
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && h.getTick() > 20 && !c.isInLava(), "out of the lava at " + h.relativeVec(c.position()) + ", health " + c.getHealth());
            h.assertTrue(h.relativeVec(c.position()).x > 8, "on the near side: " + h.relativeVec(c.position()));
            finish(h, c);
        });
    }

    /** Off the middle of its cell, with a block beside the next one: round the corner of it, not against it. */
    @GameTest(template = ARENA, timeoutTicks = 200, batch = "endgame-trek")
    public static void slipsPastTheCornerOfABlock(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        h.setBlock(new BlockPos(3, 2, 8), Blocks.CRAFTING_TABLE);
        h.setBlock(new BlockPos(3, 2, 6), Blocks.CRAFTING_TABLE);
        var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(2.98, 2, 7.7));
        c.teleportTo(at.x, at.y, at.z);
        trek(h, c, new BlockPos(2, 2, 9), 0.6);
    }

    /** Lava in the cell it was about to dig into: shut out with a block and gone round, not stood before until it is here (three of four died of that). */
    @GameTest(template = ARENA, timeoutTicks = 800, batch = "endgame-trek")
    public static void shutsOutLavaThatRunsIn(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 4; x <= 11; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 8; y++) {
                    h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        var poured = new boolean[1];
        h.onEachTick(() -> {
            BlockPos ahead = h.relativePos(c.blockPosition()).east();
            if (!poured[0] && ahead.getX() >= 6) {
                poured[0] = true;
                h.setBlock(ahead, Blocks.LAVA);
            }
        });
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Lava coming from behind while it leans over into that cell: back to the middle of its own and the block goes in (forty tries failed, and it burnt). */
    @GameTest(template = ARENA, timeoutTicks = 800, batch = "endgame-trek")
    public static void shutsOutLavaFromBehind(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 11; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 8; y++) {
                    h.setBlock(new BlockPos(x, y, z), z == 7 && y <= 3 && (x == 5 || x == 6) ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        Vec3 stand = h.absoluteVec(new Vec3(6.17, 2, 7.5));
        c.moveTo(stand.x, stand.y, stand.z);
        h.setBlock(new BlockPos(4, 2, 7), Blocks.LAVA);
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** At the bottom of a flooded shaft with a lid of rock on it: out through the lid before the air is gone. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void digsOutOfAFloodedShaft(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 6; y++) {
                    h.setBlock(new BlockPos(x, y, z), x == 6 && z == 7 && y >= 2 && y <= 5 ? Blocks.WATER : Blocks.STONE);
                }
            }
        }
        var in = h.absoluteVec(new net.minecraft.world.phys.Vec3(6.5, 2, 7.5));
        c.teleportTo(in.x, in.y, in.z);
        trek(h, c, new BlockPos(6, 7, 7), 1.5);
    }

    /** Into the purple itself, when that is where it is going. */
    @GameTest(template = ARENA, timeoutTicks = 300, batch = "endgame-trek")
    public static void walksIntoAPortal(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 6; z <= 9; z++) {
            for (int y = 1; y <= 5; y++) {
                h.setBlock(new BlockPos(9, y, z), Blocks.OBSIDIAN);
            }
        }
        for (int z = 7; z <= 8; z++) {
            for (int y = 2; y <= 4; y++) {
                h.getLevel().setBlock(h.absolutePos(new BlockPos(9, y, z)), Blocks.NETHER_PORTAL.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS, net.minecraft.core.Direction.Axis.Z), 18);
            }
        }
        trek(h, c, new BlockPos(9, 2, 7), 0.5);
    }

    /** No chest or table where one steps into a portal; a little further off is fine. */
    @GameTest(template = ARENA, timeoutTicks = 200, batch = "endgame-trek")
    public static void keepsThePortalFree(GameTestHelper h) {
        BlockPos in = CloneGameTests.litPortal(h);
        ClonePlayer c = CloneGameTests.clone(h, 5.5, 5.5, 0f, false);
        BlockPos door = in.north();
        BlockPos aside = in.north(5);
        c.moveTo(in.getX() + 0.5, in.getY(), in.getZ() - 2.5);
        h.runAfterDelay(10, () -> {
            for (var item : new net.minecraft.world.item.Item[]{Items.CHEST, Items.CRAFTING_TABLE, Items.FURNACE}) {
                c.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item));
                h.assertTrue(!c.controller().motor().placeBlockAt(door) && h.getLevel().getBlockState(door).isAir(), item + " before the portal");
            }
            h.assertTrue(c.controller().motor().placeBlockAt(aside), "but five blocks off");
            h.getLevel().removeBlock(aside, false);
            BlockPos hut = com.rlclones.ai.Builder.findSite(c, java.util.List.of());
            h.assertTrue(hut == null || hut.distSqr(in) >= 144, "a hut by the portal, " + hut);
            com.rlclones.clone.Bases.get(h.getLevel().getServer()).portals.clear();
            h.assertTrue(com.rlclones.ai.Builder.findSite(c, java.util.List.of()) != null, "there is room for one but for the portal");
            finish(h, c);
            h.succeed();
        });
    }

    /** The first pearl becomes an eye, and not one of the blaze rods is lost over it. */
    @GameTest(template = ARENA, timeoutTicks = 800, batch = "endgame-eye") // (by itself: with a portal of another test known to all it set out for the Nether instead)
    public static void makesAnEyeAndLosesNoRod(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        kit(c);
        c.getInventory().add(new ItemStack(Items.BLAZE_ROD, 7));
        c.getInventory().add(new ItemStack(Items.ENDER_PEARL));
        int fuel = com.rlclones.ai.Crafting.fuelSlot(c);
        h.assertTrue(fuel < 0 || !c.getInventory().getItem(fuel).is(Items.BLAZE_ROD), "the rods are no fuel (seven of them went under the first iron)");
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            var bag = c.getInventory();
            h.assertTrue(bag.countItem(Items.ENDER_EYE) == 1, "an eye (" + c.controller().option() + ")");
            int left = 2 * bag.countItem(Items.BLAZE_ROD) + bag.countItem(Items.BLAZE_POWDER);
            if (left != 13) {
                StringBuilder all = new StringBuilder();
                bag.items.forEach(s -> all.append(s).append(", "));
                h.fail("powder for thirteen more left, not " + left + ": " + all);
            }
            finish(h, c);
        });
    }

    /** Not a free slot, and the makings of five eyes: something it does not need goes, and the eyes are made (soak: "made" again and again for 15000 ticks). */
    @GameTest(template = ARENA, timeoutTicks = 800, batch = "endgame-eye")
    public static void aFullBagIsNoReasonForNoEyes(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        kit(c);
        c.getInventory().add(new ItemStack(Items.BLAZE_ROD, 4));
        c.getInventory().add(new ItemStack(Items.ENDER_PEARL, 5));
        c.getInventory().add(new ItemStack(Items.ENDER_EYE, 8));
        for (var junk : BuiltInRegistries.ITEM) {
            if (c.getInventory().getFreeSlot() < 0) {
                break;
            }
            if (junk instanceof net.minecraft.world.item.DyeItem || new ItemStack(junk).is(net.minecraft.tags.ItemTags.FLOWERS)) {
                c.getInventory().add(new ItemStack(junk, 7));
            }
        }
        h.assertTrue(c.getInventory().getFreeSlot() < 0, "full");
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.getInventory().countItem(Items.ENDER_EYE) == 13, "thirteen eyes (" + c.getInventory().countItem(Items.ENDER_EYE) + ", " + c.controller().option() + ", " + c.controller().crafting().trace() + ")");
            h.assertTrue(c.getInventory().contains(new ItemStack(Items.DIAMOND_PICKAXE)), "and nothing lost that it needs");
            finish(h, c);
        });
    }

    /** In the corridor, a cage of blazes at its far end that lets none out. */
    private static ClonePlayer byTheCage(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        BlockPos cage = new BlockPos(13, 2, 7);
        h.setBlock(cage, Blocks.SPAWNER);
        var spawner = (net.minecraft.world.level.block.entity.SpawnerBlockEntity) h.getBlockEntity(cage);
        spawner.setEntityId(net.minecraft.world.entity.EntityType.BLAZE, h.getLevel().random);
        var tag = spawner.saveWithoutMetadata();
        tag.putShort("RequiredPlayerRange", (short) 0);
        spawner.load(tag);
        Vec3 at = h.absoluteVec(new Vec3(5.5, 2, 7.5));
        c.moveTo(at.x, at.y, at.z);
        return c;
    }

    /** A blaze behind the wall that it can only hear: a line is dug to it (soak: thirteen of them round a fort, and 30000 ticks of waiting). */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-fort")
    public static void digsALineToABlazeItHears(GameTestHelper h) {
        ClonePlayer c = byTheCage(h);
        for (int z = 5; z <= 9; z++) {
            for (int y = 2; y <= 8; y++) {
                h.setBlock(new BlockPos(3, y, z), Blocks.NETHERRACK);
            }
        }
        var blaze = h.spawn(net.minecraft.world.entity.EntityType.BLAZE, new BlockPos(1, 3, 8));
        blaze.setNoAi(true);
        blaze.setPersistenceRequired();
        h.onEachTick(() -> {
            if (c.isAlive() && blaze.isAlive()) {
                c.controller().endgame().rodsTick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && !blaze.isAlive(), "the blaze is dead (" + blaze.getHealth() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** Wither skeletons all round the fort: they hit through a wall whoever stands near it, and not who stands in the middle. */
    @GameTest(template = ARENA, timeoutTicks = 1000, batch = "endgame-fort")
    public static void noSkeletonReachesIntoTheFort(GameTestHelper h) {
        ClonePlayer c = byTheCage(h);
        h.onEachTick(() -> {
            if (c.isAlive()) {
                c.controller().endgame().rodsTick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        var all = new java.util.ArrayList<net.minecraft.world.entity.monster.WitherSkeleton>();
        float[] least = {20};
        h.runAfterDelay(200, () -> {
            for (int i = 0; i < 3; i++) {
                var s = h.spawn(net.minecraft.world.entity.EntityType.WITHER_SKELETON, new BlockPos(9, 2, 6 + i));
                s.setPersistenceRequired();
                s.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
                all.add(s);
            }
        });
        h.onEachTick(() -> {
            all.forEach(s -> s.setTarget(c));
            least[0] = Math.min(least[0], c.getHealth());
        });
        h.runAfterDelay(900, () -> {
            com.rlclones.RLClones.LOGGER.info("ARMS least {} left {}", least[0], all.stream().filter(net.minecraft.world.entity.Entity::isAlive).count());
            h.assertTrue(least[0] >= 14, "hardly a scratch: " + least[0] + ", " + c.controller().endgame().report());
            finish(h, c);
            h.succeed();
        });
    }

    /** Fallen into a pool of lava: out by the nearest bank at once, whatever it was about. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-trek")
    public static void climbsOutOfLava(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        for (int x = 5; x <= 9; x++) {
            for (int z = 5; z <= 9; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.LAVA);
            }
        }
        BlockPos middle = h.absolutePos(new BlockPos(7, 1, 7));
        c.moveTo(middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5);
        trek(h, c, new BlockPos(12, 2, 7), 1, 4);
    }

    /** An enderman after it: up on a post of two blocks, where it cannot be hit, and down on it with the sword. */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-trek")
    public static void fightsAnEndermanFromAPost(GameTestHelper h) {
        enderman(h, 12, 14);
    }

    /** The same with the enderman at its throat already. */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-trek")
    public static void fightsAnEndermanThatIsUponIt(GameTestHelper h) {
        enderman(h, 4, 8);
    }

    /** On broken ground, where it takes a few steps to a place for a post: the shield up, and a blow after each of its (soak: seven of ten died on those steps). */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-trek")
    public static void parriesAnEndermanAtItsThroat(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= (x * 7 + z * 3) % 5 - 1 && (x != 7 || z != 7); y++) {
                    h.setBlock(new BlockPos(x, y, z), Blocks.WARPED_NYLIUM);
                }
            }
        }
        Vec3 middle = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        c.moveTo(middle.x, middle.y, middle.z);
        var man = h.spawn(net.minecraft.world.entity.EntityType.ENDERMAN, new BlockPos(9, 4, 7));
        man.setPersistenceRequired();
        h.onEachTick(() -> {
            if (c.isAlive() && man.isAlive()) {
                keepIn(h, man);
                man.setTarget(c);
                c.controller().endgame().huntEndermen(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && !man.isAlive() && c.controller().endgame().parries > 0, "it is dead and we are not (" + c.getHealth() + ", the enderman " + man.getHealth() + ", "
                    + c.controller().endgame().parries + " parries, " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** A blow the shield stops does not move it, one in the back does (soak: shot off bridges behind the shield). */
    @GameTest(template = ARENA, timeoutTicks = 200, batch = "endgame-trek")
    public static void isNotPushedBehindTheShield(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        c.setYRot(-90);
        c.setYHeadRot(-90);
        c.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
        var front = h.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(5, 2, 7));
        var back = h.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(1, 2, 7));
        h.runAfterDelay(80 /* (nobody can be hurt in the first three seconds) */, () -> {
            c.setDeltaMovement(Vec3.ZERO);
            c.hurt(c.damageSources().mobAttack(front), 5);
            h.assertTrue(c.getHealth() == 20 && c.getDeltaMovement().horizontalDistance() < 0.01, "stopped: " + c.getHealth() + " " + c.getDeltaMovement());
            c.hurt(c.damageSources().mobAttack(back), 5);
            h.assertTrue(c.getHealth() < 20, "not stopped: " + c.getHealth());
            finish(h, c);
            h.succeed();
        });
    }

    /** In the lava at the end of a trench, hurt and with food in the bag: out of it first (soak: it stood in it and ate until it was dead). */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-trek")
    public static void leavesTheLavaBeforeItEats(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 3; y++) {
                    h.setBlock(new BlockPos(x, y, z), z == 7 && x >= 6 && x <= 8 || y == 3 && z == 8 ? Blocks.AIR : Blocks.NETHERRACK);
                }
            }
        }
        Vec3 top = h.absoluteVec(new Vec3(2.5, 4, 7.5));
        c.moveTo(top.x, top.y, top.z);
        h.setBlock(new BlockPos(6, 2, 7), Blocks.LAVA);
        int[] in = {0};
        h.runAfterDelay(120, () -> {
            Vec3 end = h.absoluteVec(new Vec3(8.5, 2, 7.5));
            c.moveTo(end.x, end.y, end.z);
            c.setHealth(14);
            c.getFoodData().setFoodLevel(15);
            c.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 400, 4)); // (how long it takes is the point)
        });
        h.onEachTick(() -> {
            if (h.getTick() > 121 && in[0] < 1000) {
                in[0] += c.isInLava() ? 1 : 0;
                c.controller().endgame().tick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.runAfterDelay(260, () -> {
            h.assertTrue(!c.isInLava() && in[0] < 60, "out of it soon: " + in[0] + " ticks, " + c.controller().endgame().report());
            in[0] = 1000;
            finish(h, c);
            h.succeed();
        });
    }

    /** Lava to its knees, the nearest dry cell behind a wall: round by the way there is, not against the wall until it is dead. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-trek")
    public static void findsTheWayOutOfTheLava(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 4; y++) {
                    h.setBlock(new BlockPos(x, y, z), y < 4 && (z == 6 && x >= 5 && x <= 7 || z == 8 && x == 7 || z == 7 && x == 5) ? Blocks.AIR : Blocks.NETHERRACK);
                }
            }
        }
        h.setBlock(new BlockPos(7, 2, 6), Blocks.LAVA); // (dry two blocks south of it, past the wall; the way out is the cell at the other end, one step up)
        h.setBlock(new BlockPos(5, 2, 7), Blocks.NETHERRACK);
        h.setBlock(new BlockPos(5, 4, 7), Blocks.AIR);
        h.setBlock(new BlockPos(5, 4, 6), Blocks.AIR);
        Vec3 top = h.absoluteVec(new Vec3(2.5, 5, 7.5));
        c.moveTo(top.x, top.y, top.z);
        int[] in = {0};
        h.runAfterDelay(120, () -> {
            Vec3 end = h.absoluteVec(new Vec3(7.5, 2, 6.5));
            c.moveTo(end.x, end.y, end.z);
            c.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 400, 4));
        });
        h.onEachTick(() -> {
            if (h.getTick() > 121 && in[0] < 1000) {
                in[0] += c.isInLava() ? 1 : 0;
                c.controller().endgame().tick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.runAfterDelay(320, () -> {
            h.assertTrue(!c.isInLava() && in[0] < 150, "out of it: " + in[0] + " ticks, at " + h.relativePos(c.blockPosition()) + " " + c.controller().endgame().report());
            in[0] = 1000;
            finish(h, c);
            h.succeed();
        });
    }

    private static int falls;

    /** A fall of lava running over rough ground in the Nether, another one for each of four: past it (soak: they dammed the fall up, and that came over the top, down on their heads). One of them may have bad luck. */
    @GameTest(template = ARENA, timeoutTicks = 1500, batch = "endgame-trek")
    public static void passesALavaFall(GameTestHelper h) {
        var nether = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        var walks = new java.util.LinkedHashMap<ClonePlayer, Trek>();
        var there = new java.util.HashSet<ClonePlayer>();
        var goals = new java.util.HashMap<ClonePlayer, BlockPos>();
        ClonePlayer first = corridor(h);
        for (int i = 0; i < 4; i++) {
            ClonePlayer c = i == 0 ? first : CloneGameTests.clone(h, 2.5, 5.5 + i, -90f, false);
            kit(c);
            BlockPos o = new BlockPos(100000, 70, 100000 + 24 * falls++);
            var rnd = c.getRandom();
            double a = rnd.nextDouble() * 6, b = rnd.nextDouble() * 6;
            for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, -4, -9), o.offset(24, 9, 9))) {
                int x = p.getX() - o.getX(), y = p.getY() - o.getY(), z = p.getZ() - o.getZ();
                boolean rock = x < 0 || x > 21 || y < 0 || y > 7 || Math.abs(z) > 7 || x > 9 && x < 15
                        || y < (x < 2 || x > 16 ? 6 /* (it waits out of its reach) */ : 2 + 2.5 * Math.sin(x * 0.7 + a) * Math.cos(z * 0.6 + b));
                nether.setBlock(p, (rock ? Blocks.NETHERRACK : Blocks.AIR).defaultBlockState(), 2);
            }
            nether.setBlock(o.offset(4 + rnd.nextInt(6), 7, 2 * rnd.nextInt(3) - 2), Blocks.LAVA.defaultBlockState(), 3);
            c.teleportTo(nether, o.getX() + 0.5, o.getY() + 6, o.getZ() + 0.5, -90, 0);
            walks.put(c, new Trek(c, c.controller().motor()));
            goals.put(c, o.offset(18, 6, 0));
        }
        h.onEachTick(() -> {
            if (h.getTick() > 250) { // (it has run down)
                walks.forEach((c, trek) -> {
                    if (c.isAlive() && !there.contains(c)) {
                        if (trek.to(goals.get(c), 1) == Trek.Status.ARRIVED) {
                            there.add(c);
                        }
                        c.controller().motor().tick();
                    }
                });
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(there.size() >= 3, there.size() + " of 4 past it");
            walks.keySet().forEach(c -> finish(h, c));
        });
    }

    /** A current that carries it off at one spot of the straight way: round that spot, not at it for ever. */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void goesRoundWhereItIsSweptAway(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        int[] swept = {0};
        h.onEachTick(() -> {
            BlockPos at = c.blockPosition().subtract(h.absolutePos(BlockPos.ZERO));
            if (at.getX() == 7 && at.getZ() == 7) {
                Vec3 back = h.absoluteVec(new Vec3(2.5, 2, 7.5));
                c.teleportTo(back.x, back.y, back.z);
                swept[0]++;
            }
            h.assertTrue(swept[0] < 12, "swept away twelve times at the same spot");
        });
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Magma seen through a hole nobody fits through: given up once, and then it has the time for its work. */
    @GameTest(template = ARENA, timeoutTicks = 1500, batch = "endgame-trek")
    public static void givesUpWhatItCannotClean(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int z = 5; z <= 9; z++) {
            for (int y = 2; y <= 8; y++) {
                if (y != 3 || z != 7) {
                    h.setBlock(new BlockPos(6, y, z), Blocks.BEDROCK);
                }
            }
        }
        h.setBlock(new BlockPos(12, 3, 7), Blocks.MAGMA_BLOCK);
        c.getCloneBrain().learnHarmful("minecraft:magma_block");
        c.setAiEnabled(true);
        int[] busy = {0};
        h.startSequence().thenExecuteFor(1300, () -> {
            if (h.getTick() % 40 == 0 && c.controller().cleanTarget() == null) {
                Vec3 at = h.absoluteVec(new Vec3(4.5, 2, 7.5)); // before the hole, its eyes on it
                c.teleportTo(h.getLevel(), at.x, at.y, at.z, -90, 0);
            }
            busy[0] += c.controller().cleanTarget() != null ? 1 : 0;
        }).thenExecute(() -> {
            com.rlclones.RLClones.LOGGER.info("CLEAN busy {} of 1300", busy[0]);
            h.assertTrue(busy[0] > 0 && busy[0] < 500, "at it for " + busy[0] + " of 1300 ticks");
            finish(h, c);
        }).thenSucceed();
    }

    /** A bow burns, too, and is of no use without arrows: kept all the same. */
    @GameTest(template = ARENA, timeoutTicks = 100, batch = "endgame-trek")
    public static void keepsItsBow(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        var bag = c.getInventory();
        bag.clearContent();
        bag.add(new ItemStack(Items.IRON_SWORD));
        bag.add(new ItemStack(Items.BOW));
        bag.add(new ItemStack(Items.RAW_COPPER, 2));
        h.assertTrue(com.rlclones.ai.Crafting.fuelSlot(c) < 0, "burns slot " + com.rlclones.ai.Crafting.fuelSlot(c));
        h.assertTrue(!com.rlclones.ai.Storage.unneededSlots(c).contains(1), "puts it away");
        bag.add(new ItemStack(Items.COAL));
        h.assertTrue(com.rlclones.ai.Crafting.fuelSlot(c) == 3, "coal it is");
        finish(h, c);
        h.succeed();
    }

    /** A ghast's fireball comes at it: struck back, not caught with the shield. */
    @GameTest(template = ARENA, timeoutTicks = 200, batch = "endgame-trek")
    public static void strikesTheFireballBack(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        Vec3 at = c.position();
        var ball = new net.minecraft.world.entity.projectile.LargeFireball[1];
        boolean[] struck = {false};
        h.onEachTick(() -> {
            if (h.getTick() == 80) { // (it can be hurt from then on)
                ball[0] = h.spawn(net.minecraft.world.entity.EntityType.FIREBALL, new Vec3(12.5, 3, 9)); // (for somebody beside it)
                ball[0].setDeltaMovement(-0.8, 0, 0);
                ball[0].xPower = -0.1;
            }
            if (ball[0] != null && c.isAlive()) {
                c.controller().endgame().strikesBack();
                c.controller().motor().tick();
                struck[0] |= ball[0].getOwner() == c && ball[0].getDeltaMovement().x > 0;
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(h.getTick() > 130, "not yet");
            h.assertTrue(struck[0] && c.getHealth() > 19 && c.position().distanceTo(at) < 0.5, "hp " + c.getHealth() + " moved " + c.position().distanceTo(at) + " struck " + struck[0]);
            finish(h, c);
        });
    }

    /** On the rim of a hole, over no block of its own, and one step down on the other side of it: across, not down the hole. */
    @GameTest(template = ARENA, timeoutTicks = 300, batch = "endgame-trek")
    public static void stepsAcrossTheHoleItStandsOver(GameTestHelper h) {
        var nether = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        ClonePlayer c = corridor(h);
        kit(c);
        BlockPos o = new BlockPos(100000, 100, 100000 + 24 * falls++);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-5, -34, -5), o.offset(9, 4, 5))) {
            int x = p.getX() - o.getX(), y = p.getY() - o.getY(), z = p.getZ() - o.getZ();
            boolean rock = Math.abs(z) > 0 || x < -3 || y < (x < 0 ? 0 : x == 0 ? -30 : -1);
            nether.setBlock(p, (rock ? Blocks.OBSIDIAN : Blocks.AIR).defaultBlockState(), 2);
        }
        c.teleportTo(nether, o.getX() + 0.2, o.getY(), o.getZ() + 0.5, -90, 0);
        Trek trek = new Trek(c, c.controller().motor());
        boolean[] there = {false};
        h.onEachTick(() -> {
            if (h.getTick() > 80 && c.isAlive() && !there[0]) {
                there[0] = trek.to(o.offset(6, -1, 0), 1) == Trek.Status.ARRIVED;
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(there[0], "at " + c.blockPosition().subtract(o) + " hp " + c.getHealth() + " " + trek.debug);
            h.assertTrue(c.getHealth() > 19, "hp " + c.getHealth());
            finish(h, c);
        });
    }

    /** On the way straight down when another one, further down the same shaft, has dug on: it does not take away its own floor over the hole. */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void looksBeforeItDigsItsFloorAway(GameTestHelper h) {
        var nether = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        ClonePlayer c = corridor(h);
        kit(c);
        BlockPos o = new BlockPos(100000, 100, 100000 + 24 * falls++);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-6, -34, -6), o.offset(6, 4, 6))) {
            nether.setBlock(p, Blocks.NETHERRACK.defaultBlockState(), 2);
        }
        nether.setBlock(o, Blocks.AIR.defaultBlockState(), 2);
        nether.setBlock(o.above(), Blocks.AIR.defaultBlockState(), 2);
        c.teleportTo(nether, o.getX() + 0.5, o.getY(), o.getZ() + 0.5, -90, 0);
        Trek trek = new Trek(c, c.controller().motor());
        boolean[] dug = {false, false};
        float[] least = {20};
        h.onEachTick(() -> {
            least[0] = Math.min(least[0], c.isAlive() ? c.getHealth() : 0);
            if (h.getTick() > 80 && c.isAlive() && !dug[1]) { // (it can be hurt from then on)
                BlockPos feet = c.blockPosition();
                if (!dug[0] && feet.getY() < o.getY() - 3 && c.onGround()) {
                    dug[0] = true;
                    for (int k = 2; k < 25; k++) {
                        nether.setBlock(feet.below(k), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                dug[1] = trek.to(o.below(28), 1) == Trek.Status.ARRIVED && c.onGround();
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(dug[1] && dug[0], "still at " + c.blockPosition().subtract(o) + " hp " + least[0]);
            h.assertTrue(least[0] > 12, "fell: hp " + least[0]);
            finish(h, c);
        });
    }

    /** At the bottom of a flooded shaft and nearly out of breath: up. */
    @GameTest(template = ARENA, timeoutTicks = 300, batch = "endgame-trek")
    public static void comesUpForAir(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 6; y++) {
                    h.setBlock(new BlockPos(x, y, z), x >= 5 && x <= 7 && z >= 6 && z <= 8 ? Blocks.WATER : Blocks.STONE);
                }
            }
        }
        Vec3 bottom = h.absoluteVec(new Vec3(6.5, 2, 7.5));
        c.moveTo(bottom.x, bottom.y, bottom.z);
        c.setAirSupply(110);
        int[] done = {0};
        h.onEachTick(() -> {
            if (done[0] == 0) {
                c.controller().endgame().tick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(h.getTick() > 20 && c.getAirSupply() > 200 && c.getHealth() == 20, "breath: " + c.getAirSupply() + " " + c.getHealth() + " " + h.relativePos(c.blockPosition()) + " " + c.controller().endgame().report());
            done[0] = 1;
            finish(h, c);
        });
    }

    /** Raw iron on the ground and a full bag: something goes for it, and it does not stand there for good (soak: 20000 ticks). */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void makesRoomForTheIron(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 4)}) {
            c.getInventory().add(s);
        }
        for (var junk : BuiltInRegistries.ITEM) {
            if (junk instanceof net.minecraft.world.item.DyeItem || new ItemStack(junk).is(net.minecraft.tags.ItemTags.CANDLES)) {
                c.getInventory().add(new ItemStack(junk, 7));
            }
        }
        while (c.getInventory().getFreeSlot() >= 0) {
            c.getInventory().add(c.getInventory().getFreeSlot(), new ItemStack(Items.WHITE_BANNER, 16));
        }
        h.spawnItem(Items.RAW_IRON, 8.5f, 2f, 7.5f);
        h.onEachTick(() -> {
            if (c.isAlive() && c.getInventory().countItem(Items.RAW_IRON) == 0) {
                c.controller().endgame().tick(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.getInventory().countItem(Items.RAW_IRON) == 1, "the iron is in the bag (" + c.getInventory().getFreeSlot() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** The blocks round a clone, top down, a row for each z: ~ a source of lava, 1-8 running lava, # solid, @ the clone. */
    private static String lavaMap(ClonePlayer c) {
        StringBuilder sb = new StringBuilder();
        for (int y = 3; y >= -2; y--) {
            sb.append("\n    y").append(c.getBlockY() + y);
            for (int z = -4; z <= 4; z++) {
                sb.append(' ');
                for (int x = -4; x <= 4; x++) {
                    BlockPos p = c.blockPosition().offset(x, y, z);
                    var st = c.level().getBlockState(p);
                    sb.append(!st.getFluidState().isEmpty() ? st.getFluidState().isSource() ? "~" : "" + st.getFluidState().getAmount() : x == 0 && z == 0 && y >= 0 && y < 2 ? "@" : st.blocksMotion() ? "#" : ".");
                }
            }
        }
        return sb.toString();
    }

    /** Two of them, one on each side. */
    @GameTest(template = ARENA, timeoutTicks = 1600, batch = "endgame-trek")
    public static void fightsTwoEndermen(GameTestHelper h) {
        var other = h.spawn(net.minecraft.world.entity.EntityType.ENDERMAN, new BlockPos(7, 2, 9));
        h.onEachTick(() -> {
            if (other.isAlive() && h.getLevel().getNearestPlayer(h.absoluteVec(new Vec3(7.5, 2, 7.5)).x, h.absoluteVec(new Vec3(7.5, 2, 7.5)).y, h.absoluteVec(new Vec3(7.5, 2, 7.5)).z, 7, false) instanceof ClonePlayer c) {
                keepIn(h, other);
                other.setTarget(c);
            }
        });
        enderman(h, 9, 6);
    }

    /** Gone off out of the box, from where it could not come back: in again. */
    private static void keepIn(GameTestHelper h, net.minecraft.world.entity.Mob man) {
        Vec3 at = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        if (Math.abs(man.getX() - at.x) > 6.5 || Math.abs(man.getZ() - at.z) > 2.5 || Math.abs(man.getY() - at.y) > 7) {
            Vec3 in = h.absoluteVec(new Vec3(12.5, 2, 7.5));
            man.teleportTo(in.x, in.y, in.z);
        }
    }

    private static void enderman(GameTestHelper h, int x, float health) {
        ClonePlayer c = corridor(h);
        kit(c);
        var man = h.spawn(net.minecraft.world.entity.EntityType.ENDERMAN, new BlockPos(x, 2, 7));
        man.setPersistenceRequired();
        Vec3 stand = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        if (x > 5 && x < 12) {
            c.moveTo(stand.x, stand.y, stand.z);
        }
        h.onEachTick(() -> {
            if (c.isAlive() && man.isAlive()) {
                keepIn(h, man);
                man.setTarget(c);
                c.controller().endgame().huntEndermen(h.getLevel().getGameTime());
                c.controller().motor().tick();
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && !man.isAlive() && c.getHealth() >= health, "it is dead and we are well (" + c.getHealth() + ", the enderman " + man.getHealth() + " at "
                    + man.position().subtract(c.position()) + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** Rods enough between two of them, though neither has seven: both go on to the pearls. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-rods")
    public static void theRodsOfAllCount(GameTestHelper h) {
        ClonePlayer[] all = {corridor(h), CloneGameTests.clone(h, 10.5, 7.5, 0f, false)};
        var nether = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        for (int i = 0; i < 2; i++) {
            kit(all[i]);
            all[i].getInventory().add(new ItemStack(Items.BLAZE_ROD, 4 - i));
            all[i].teleportTo(nether, 8.5 + i * 3, 128, 8.5, 0, 0);
        }
        java.util.function.BiConsumer<com.rlclones.ai.Endgame.Stage, String> is = (stage, why) -> {
            for (ClonePlayer c : all) {
                c.controller().endgame().tick(nether.getGameTime());
                h.assertTrue(c.controller().endgame().stage() == stage, why + ": " + c.controller().endgame().stage());
            }
        };
        h.runAfterDelay(10, () -> is.accept(com.rlclones.ai.Endgame.Stage.FORTRESS, "seven rods in all, none to lose"));
        h.runAfterDelay(20, () -> all[1].getInventory().add(new ItemStack(Items.BLAZE_ROD, 3)));
        h.runAfterDelay(130, () -> {
            is.accept(com.rlclones.ai.Endgame.Stage.PEARLS, "ten rods in all");
            finish(h, all);
            h.succeed();
        });
    }

    /** The fortress and the warped forest one of them has seen are where all the others go. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-told")
    public static void goesWhereAnotherHasBeen(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        var nether = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        c.teleportTo(nether, 8.5, 128, 8.5, 0, 0);
        var known = com.rlclones.clone.Bases.get(h.getLevel().getServer());
        BlockPos fire = known.blazeSpawner = new BlockPos(8, 128, 208);
        BlockPos wood = known.warpedForest = new BlockPos(208, 128, 8);
        java.util.function.Consumer<BlockPos> goes = to -> {
            for (int i = 0; i < 2; i++) {
                c.controller().endgame().tick(nether.getGameTime());
            }
            h.assertTrue(c.controller().endgame().report().contains(to.toShortString()), "to " + to.toShortString() + ": " + c.controller().endgame().report());
        };
        h.runAfterDelay(20, () -> {
            goes.accept(fire);
            c.getInventory().add(new ItemStack(Items.BLAZE_ROD, 10));
        });
        h.runAfterDelay(130, () -> {
            goes.accept(wood);
            known.blazeSpawner = known.warpedForest = null;
            finish(h, c);
            h.succeed();
        });
    }

    /** Thirteen pearls between three of them: all to the one with most, and the rods it lacks. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-pool")
    public static void putsThePearlsTogether(GameTestHelper h) {
        ClonePlayer[] all = {corridor(h), CloneGameTests.clone(h, 10.5, 7.5, 0f, false), CloneGameTests.clone(h, 12.5, 7.5, 0f, false)};
        int[] has = {4, 5, 4};
        for (int i = 0; i < all.length; i++) {
            kit(all[i]);
            all[i].getInventory().add(new ItemStack(Items.ENDER_PEARL, has[i]));
            all[i].getInventory().add(new ItemStack(Items.BLAZE_ROD, 7 - has[i]));
        }
        h.onEachTick(() -> {
            for (ClonePlayer c : all) {
                if (c.isAlive()) {
                    c.controller().endgame().huntEndermen(h.getLevel().getGameTime());
                    c.controller().motor().tick();
                }
            }
        });
        h.succeedWhen(() -> {
            int[] now = java.util.Arrays.stream(all).mapToInt(c -> c.getInventory().countItem(Items.ENDER_PEARL)).toArray();
            h.assertTrue(now[1] == 13 && all[1].getInventory().countItem(Items.BLAZE_ROD) >= 7, "one has all thirteen, and seven rods: " + java.util.Arrays.toString(now) + " " + all[0].controller().endgame().report());
            finish(h, all);
        });
    }

    /** What it is after next follows from its bag. */
    @GameTest(template = ARENA, timeoutTicks = 100, batch = "endgame-trek")
    public static void theBagSaysWhatIsNext(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        var bag = c.getInventory();
        java.util.function.BiConsumer<com.rlclones.ai.Endgame.Stage, String> is = (stage, why) -> {
            var now = c.controller().endgame().stage();
            h.assertTrue(now == stage, why + ": " + now + " and not " + stage);
        };
        h.runAfterDelay(20, () -> {
            is.accept(com.rlclones.ai.Endgame.Stage.NONE, "no food and no wood");
            bag.add(new ItemStack(Items.BREAD, 8));
            bag.add(new ItemStack(Items.OAK_LOG, 4));
            is.accept(com.rlclones.ai.Endgame.Stage.IRON, "a stone pickaxe, food, wood and blocks");
            bag.add(new ItemStack(Items.IRON_PICKAXE));
            is.accept(com.rlclones.ai.Endgame.Stage.IRON, "an iron pickaxe and no armour");
            bag.add(new ItemStack(Items.RAW_IRON, 26));
            is.accept(com.rlclones.ai.Endgame.Stage.DIAMONDS, "an iron pickaxe, and iron for the armour");
            bag.clearContent();
            bag.add(new ItemStack(Items.ENDER_EYE, 13));
            is.accept(com.rlclones.ai.Endgame.Stage.STRONGHOLD, "thirteen eyes");
            kit(c);
            for (int i = 0; i < bag.items.size(); i++) {
                if (bag.items.get(i).is(Items.DIAMOND_PICKAXE)) {
                    bag.items.set(i, new ItemStack(Items.COBBLESTONE, 64));
                }
            }
        });
        h.runAfterDelay(25 /* (the armour counts from the next tick) */, () -> {
            is.accept(com.rlclones.ai.Endgame.Stage.STRONGHOLD, "thirteen eyes and stone pickaxes"); // (soak: down for iron with them)
            c.controller().endgame().tick(h.getLevel().getGameTime()); // (it is on its way)
            bag.clearOrCountMatchingItems(s -> s.is(Items.ENDER_EYE), 2, bag);
            is.accept(com.rlclones.ai.Endgame.Stage.STRONGHOLD, "two of them thrown");
            bag.clearOrCountMatchingItems(s -> s.is(net.minecraft.tags.ItemTags.LOGS), 14, bag);
            is.accept(com.rlclones.ai.Endgame.Stage.STRONGHOLD, "under way with little wood");
            var bases = com.rlclones.clone.Bases.get(h.getLevel().getServer());
            var portal = bases.endPortal;
            bag.clearContent();
            bases.endPortal = c.blockPosition().east(5);
            is.accept(com.rlclones.ai.Endgame.Stage.GO_END, "the portal is lit, beside it");
            bases.endPortal = portal;
            finish(h, c);
            h.succeed();
        });
    }

    /** On the way to the End without a pickaxe: three of them at one table, not one now and another table for the next (soak: out of wood half way, the rest by hand). */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-trek")
    public static void makesThreePickaxesAtOneTable(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        kit(c);
        var bag = c.getInventory();
        bag.items.replaceAll(s -> s.getItem() instanceof net.minecraft.world.item.PickaxeItem || s.is(Items.CRAFTING_TABLE) || s.is(Items.COBBLESTONE) || s.is(Items.OAK_LOG) ? ItemStack.EMPTY : s);
        bag.add(new ItemStack(Items.OAK_LOG, 12));
        bag.add(new ItemStack(Items.COBBLESTONE, 9));
        bag.add(new ItemStack(Items.NETHERRACK, 64)); // (to build with)
        bag.add(new ItemStack(Items.ENDER_EYE, 13));
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(bag.countItem(Items.STONE_PICKAXE) == 3, bag.countItem(Items.STONE_PICKAXE) + " pickaxes, " + c.controller().option() + " " + c.controller().endgame().report() + " " + c.controller().crafting().trace());
            finish(h, c);
        });
    }

    /** Three pieces of raw iron, far from any furnace: the pickaxe is made of them where it stands (soak: ten of twelve had one after 27000 ticks, two before). */
    @GameTest(template = ARENA, timeoutTicks = 2000, batch = "endgame-trek")
    public static void makesTheIronPickaxeOnTheSpot(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.setAiEnabled(true);
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.RAW_IRON, 4) /* (one for a shield) */, new ItemStack(Items.COAL, 4), new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 6)}) {
            c.getInventory().add(s);
        }
        h.succeedWhen(() -> {
            h.assertTrue(c.getOffhandItem().is(Items.SHIELD) || c.getInventory().contains(new ItemStack(Items.SHIELD)), "a shield first (" + c.controller().option() + ", " + c.controller().endgame().report() + ")");
            h.assertTrue(c.getInventory().contains(new ItemStack(Items.IRON_PICKAXE)), "an iron pickaxe (" + c.controller().option() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** Two dozen pieces of raw iron at once: the pickaxe as soon as three of them are done, and the suit out of several furnaces (soak: all in one, and left there after 4000 ticks of the 4400 it takes). */
    @GameTest(template = ARENA, timeoutTicks = 4000, batch = "endgame-trek")
    public static void severalFurnacesForALotOfIron(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.setAiEnabled(true);
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.RAW_IRON, 31), new ItemStack(Items.COAL, 8), new ItemStack(Items.COBBLESTONE, 64),
                new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 6)}) {
            c.getInventory().add(s);
        }
        h.setBlock(new BlockPos(5, 2, 5), Blocks.FURNACE); // somebody else's copper is in the one that stands there
        var theirs = (net.minecraft.world.level.block.entity.FurnaceBlockEntity) h.getBlockEntity(new BlockPos(5, 2, 5));
        theirs.setItem(0, new ItemStack(Items.RAW_COPPER, 9));
        theirs.setItem(2, new ItemStack(Items.COPPER_INGOT, 5));
        c.getInventory().add(new ItemStack(Items.RAW_COPPER, 7));
        c.getInventory().add(new ItemStack(Items.RAW_GOLD, 2));
        long[] pick = {0};
        h.onEachTick(() -> pick[0] = pick[0] == 0 && c.getInventory().contains(new ItemStack(Items.IRON_PICKAXE)) ? h.getTick() : pick[0]);
        h.succeedWhen(() -> {
            h.assertTrue(pick[0] > 0 && pick[0] < 1500 && c.getArmorValue() >= 15, "pickaxe at " + pick[0] + " armour " + c.getArmorValue() + " (" + c.controller().option() + ", " + c.controller().endgame().report() + ") raw "
                    + c.getInventory().countItem(Items.RAW_IRON) + " ingots " + c.getInventory().countItem(Items.IRON_INGOT));
            finish(h, c);
        });
    }

    /** Ore round the corner in the wall of a gallery, behind the rock from wherever one first stands: got out in the time it takes to dig, not looked at for 1200 ticks (soak: nearly every one of them). */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void digsOreRoundTheCorner(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 5; y++) {
                    h.setBlock(new BlockPos(x, y, z), z == 7 && (y == 2 || y == 3) && x <= 7 ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        BlockPos[] ores = {new BlockPos(8, 1, 8), new BlockPos(5, 1, 6), new BlockPos(8, 4, 6)};
        for (BlockPos o : ores) {
            h.setBlock(o, Blocks.IRON_ORE);
            c.controller().perception().noteBlock(h.absolutePos(o));
        }
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.COAL, 16), new ItemStack(Items.COBBLESTONE, 32),
                new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 16)}) {
            c.getInventory().add(s);
        }
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            long left = java.util.Arrays.stream(ores).filter(o -> h.getBlockState(o).is(Blocks.IRON_ORE)).count();
            h.assertTrue(left == 0, left + " left (" + c.controller().option() + " at " + h.relativePos(c.blockPosition()).toShortString() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** Coal in the floor it stands on, over a cave: it does not go down the hole after it. */
    @GameTest(template = ARENA, timeoutTicks = 700, batch = "endgame-trek")
    public static void doesNotFallAfterTheCoal(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 11; y++) {
                    boolean room = z == 7 && (y == 8 || y == 9) && x <= 9;
                    boolean cave = y >= 1 && y <= 6 && x >= 2 && x <= 4;
                    h.setBlock(new BlockPos(x, y, z), room || cave ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        h.setBlock(new BlockPos(3, 7, 7), Blocks.COAL_ORE);
        c.controller().perception().noteBlock(h.absolutePos(new BlockPos(3, 7, 7)));
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.STONE, 64),
                new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 16)}) {
            c.getInventory().add(s);
        }
        var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(3.5, 8, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        c.setAiEnabled(true);
        h.onEachTick(() -> h.assertTrue(h.getTick() >= 300 || c.isAlive() && c.fallDistance < 4, "falling " + c.fallDistance + " at " + h.relativePos(c.blockPosition()).toShortString() + " "
                + c.controller().option() + ", " + c.controller().endgame().report()));
        h.runAtTickTime(300, () -> {
            finish(h, c);
            h.succeed();
        });
    }

    /** With the iron pickaxe, and iron for a suit of armour: made and put on where it stands. */
    @GameTest(template = ARENA, timeoutTicks = 8000, batch = "endgame-trek")
    public static void makesItsArmourOnTheSpot(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.setAiEnabled(true);
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.RAW_IRON, 32) /* (sword, shield and bucket take six) */, new ItemStack(Items.RAW_COPPER, 20), new ItemStack(Items.COAL, 8),
                new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 6)}) {
            c.getInventory().add(s);
        }
        h.succeedWhen(() -> {
            h.assertTrue(c.getArmorValue() >= 15 && c.getInventory().countItem(Items.IRON_SWORD) > 0, "armour " + c.getArmorValue() + " and a sword (" + c.controller().option() + ", " + c.controller().endgame().report() + ") raw " + c.getInventory().countItem(Items.RAW_IRON)
                    + " ingots " + c.getInventory().countItem(Items.IRON_INGOT));
            finish(h, c);
        });
    }

    /** After something at the bottom, as fast as it can and with its eyes on it: up for air all the same, in time. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-trek")
    public static void comesUpForAirWhileItChases(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 2; y <= 7; y++) {
                    h.setBlock(new BlockPos(x, y, z), Blocks.WATER);
                }
            }
        }
        Vec3 at = h.absoluteVec(new Vec3(3.5, 2, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        c.setAirSupply(110);
        float[] least = {c.getHealth()};
        h.onEachTick(() -> {
            var motor = c.controller().motor();
            Vec3 prey = h.absoluteVec(new Vec3(h.getTick() / 60 % 2 == 0 ? 12.5 : 2.5, 2, 7.5));
            motor.navigate(prey, 0.5, true);
            motor.lookAt(prey);
            motor.tick();
            least[0] = Math.min(least[0], c.getHealth());
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.getAirSupply() > 230, "air " + c.getAirSupply() + " at y " + (c.getY() - h.absoluteVec(Vec3.ZERO).y));
            h.assertTrue(least[0] >= c.getMaxHealth(), "nearly drowned: " + least[0]);
            finish(h, c);
        });
    }

    /** The last pickaxe broke in a shaft one block wide in the deep rock, wood and stone in the bag: a new one there, and not all the way up by hand. */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void makesAPickaxeInAShaft(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 8; y++) {
                    h.setBlock(new BlockPos(x, y, z), x == 7 && z == 7 && (y == 2 || y == 3) ? Blocks.AIR : Blocks.DEEPSLATE);
                }
            }
        }
        var bag = c.getInventory();
        bag.clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_SWORD), new ItemStack(Items.BREAD, 8), new ItemStack(Items.COBBLESTONE, 40), new ItemStack(Items.OAK_PLANKS, 20), new ItemStack(Items.RAW_IRON, 2)}) {
            bag.add(s);
        }
        Vec3 at = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        c.setAiEnabled(true);
        var did = new StringBuilder();
        h.onEachTick(() -> {
            if (h.getTick() % 100 == 0) {
                did.append(' ').append(h.getTick()).append(':').append(c.controller().option()).append('/').append(c.controller().idleWhy).append('/').append(c.controller().crafting().debug(), 0, 60);
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(bag.countItem(Items.STONE_PICKAXE) > 0, c.controller().endgame().report() + did);
            finish(h, c);
        });
    }

    /** No pickaxe left and nothing to make one of, in a cave without a way out not far below the grass: up and out of it, and on to where it last felled a tree. */
    @GameTest(template = ARENA, timeoutTicks = 5000, batch = "endgame-trek")
    public static void digsOutAndGoesToTheTrees(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        BlockPos at = h.absolutePos(new BlockPos(7, 2, 7));
        at = c.controller().endgame().dryLand(at).below(9);
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-4, -1, -4), at.offset(4, 5, 4))) {
            boolean in = Math.abs(p.getX() - at.getX()) < 3 && Math.abs(p.getZ() - at.getZ()) < 3 && p.getY() >= at.getY() && p.getY() < at.getY() + 3;
            h.getLevel().setBlockAndUpdate(p, (in ? Blocks.AIR : Blocks.DIRT).defaultBlockState());
        }
        var bag = c.getInventory();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_SWORD), new ItemStack(Items.BREAD, 8), new ItemStack(Items.DIRT, 40), new ItemStack(Items.OAK_LOG, 6)}) {
            bag.add(s);
        }
        c.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        BlockPos trees = at.offset(60, 9, 0);
        c.controller().onBlockBroken(Blocks.OAK_LOG.defaultBlockState(), trees);
        c.setAiEnabled(true);
        h.runAfterDelay(20, () -> { // (off for iron; and then it broke)
            h.assertTrue(c.controller().endgame().digs(), "digs");
            bag.items.replaceAll(s -> s.is(Items.STONE_PICKAXE) || s.is(Items.OAK_LOG) || s.is(Items.OAK_PLANKS) || s.is(Items.STICK) || s.is(Items.CRAFTING_TABLE) || s.is(Items.COBBLESTONE) ? ItemStack.EMPTY : s);
        });
        var did = new StringBuilder();
        boolean[] wood = new boolean[1];
        h.onEachTick(() -> {
            wood[0] |= com.rlclones.ai.Senses.hasKnownResource(c.controller().perception(), c, com.rlclones.ai.Perception.BlockKind.LOG, 32); // (others seen on the way: as good)
            if (h.getTick() % 250 == 0) {
                did.append(' ').append(h.getTick()).append(':').append(c.controller().option()).append('/').append(c.controller().idleWhy).append('@').append(c.blockPosition().toShortString());
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(com.rlclones.ai.Motor.horizontalDistance(c.position(), Vec3.atCenterOf(trees)) < 24 || wood[0], "at " + c.blockPosition().toShortString() + " for " + trees.toShortString() + " " + c.controller().option() + " " + c.controller().endgame().report() + did);
            finish(h, c);
        });
    }

    /** Afloat in a flooded shaft, no pickaxe: something to stand on before it digs (five times as slow afloat, and it gave each block up half way; soak: 30000 ticks, 29 pieces of iron in the bag). */
    @GameTest(template = ARENA, timeoutTicks = 2400, batch = "endgame-trek")
    public static void standsToDigInAFloodedShaft(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 8; y++) {
                    boolean shaft = x == 7 && z == 7 && y >= 2 && y <= 5;
                    h.setBlock(new BlockPos(x, y, z), shaft && y <= 4 ? Blocks.WATER : shaft || x >= 10 && z == 7 && y >= 7 ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.COBBLESTONE, 20));
        Vec3 at = h.absoluteVec(new Vec3(7.5, 4, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        trek(h, c, new BlockPos(11, 7, 7), 1.5);
    }

    /** The same in a flooded cave, three wide and full to the roof but for a hand's breadth at one side (soak: four stuck in such places until they drowned). */
    @GameTest(template = ARENA, timeoutTicks = 2400, batch = "endgame-trek")
    public static void digsOnFromAFloodedCave(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 4; z <= 10; z++) {
                for (int y = 1; y <= 9; y++) {
                    boolean cave = Math.abs(x - 6) <= 1 && Math.abs(z - 7) <= 1 && y >= 2 && y <= 6;
                    h.setBlock(new BlockPos(x, y, z), cave && (y < 6 || x > 5) ? Blocks.WATER : cave || x >= 11 && z == 7 && y >= 2 && y <= 3 ? Blocks.AIR : Blocks.STONE);
                }
            }
        }
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        c.getInventory().add(new ItemStack(Items.COBBLESTONE, 40));
        Vec3 at = h.absoluteVec(new Vec3(5.5, 4.5, 7.5));
        c.teleportTo(at.x, at.y, at.z);
        trek(h, c, new BlockPos(12, 2, 7), 1.5, 8);
    }

    /** Deep down with the diamond pickaxe and no portal known: obsidian from the lava, a flint from the gravel, the lighter made, up, and the frame put up and lit. */
    @GameTest(template = ARENA, timeoutTicks = 12000, batch = "endgame-portal")
    public static void makesAPortalOfItsOwn(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        for (int x = 9; x <= 12; x++) {
            for (int z = 6; z <= 8; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.LAVA);
            }
        }
        h.setBlock(new BlockPos(2, 2, 9), Blocks.GRAVEL);
        for (int y = 9; y <= 12; y++) {
            h.setBlock(new BlockPos(3, y, 7), Blocks.STONE); // (a way out through the bedrock)
        }
        kit(c);
        var bag = c.getInventory();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.WATER_BUCKET), new ItemStack(Items.OBSIDIAN, 8), new ItemStack(Items.FLINT), new ItemStack(Items.IRON_INGOT, 1), new ItemStack(Items.COBBLESTONE, 64)}) {
            bag.add(s);
        }
        c.setAiEnabled(true);
        var did = new StringBuilder();
        h.onEachTick(() -> {
            if (h.getTick() % 500 == 0) {
                did.append(" | ").append(h.getTick()).append(' ').append(c.controller().option()).append('/').append(c.controller().idleWhy).append(' ').append(c.blockPosition().toShortString()).append(' ').append(c.controller().endgame().report().split("lacks|\\|")[0])
                        .append(" obsidian ").append(bag.countItem(Items.OBSIDIAN));
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.controller().portals().portalsBuilt > 0, c.controller().portals().debug + " " + c.controller().endgame().report() + did);
            finish(h, c);
            CloneGameTests.clearBases(h);
        });
    }

    /** Raw fish that is kept for the furnace is no meal: not set about over and over (soak: 100000 ticks); badly hurt it is one. */
    @GameTest(template = ARENA, batch = "endgame-trek")
    public static void rawFishIsNoMealYet(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.getInventory().clearContent();
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.SALMON, 2));
        c.getInventory().add(new ItemStack(Items.SALMON, 2));
        c.getFoodData().setFoodLevel(13);
        h.assertTrue(!com.rlclones.ai.Senses.hasFood(c), "raw salmon counts as food");
        c.setHealth(6);
        h.assertTrue(com.rlclones.ai.Senses.hasFood(c), "badly hurt it does not");
        finish(h, c);
        h.succeed();
    }

    /** Badly hurt on a ledge, walled in but for the side of the drop, where no block holds, and a skeleton within reach over there: it is hit, not looked at. */
    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "endgame-trek")
    public static void strikesThroughTheGapInItsCover(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 3; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 5; y++) {
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.LAVA : (x == 4 || x == 7 || x == 8) && y == 5 ? Blocks.STONE : Blocks.AIR);
                }
            }
        }
        Vec3 at = h.absoluteVec(new Vec3(7.5, 6, 7.5));
        c.moveTo(at.x, at.y, at.z);
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.IRON_SWORD), new ItemStack(Items.COBBLESTONE, 32), new ItemStack(Items.COOKED_BEEF, 8)}) {
            c.getInventory().add(s);
        }
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        c.setHealth(9);
        c.getFoodData().setFoodLevel(12);
        var foe = h.spawn(net.minecraft.world.entity.EntityType.SKELETON, new BlockPos(4, 6, 7));
        foe.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        foe.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET)); // (by day)
        foe.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);
        foe.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        foe.setPersistenceRequired();
        h.onEachTick(() -> foe.setTarget(c));
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && !foe.isAlive(), "the skeleton " + foe.getHealth() + ", we " + c.getHealth() + " at " + h.relativePos(c.blockPosition()).toShortString() + " " + c.controller().option() + " " + c.controller().endgame().report());
            finish(h, c);
        });
    }

    /** Badly hurt, too hungry to heal, and nothing but rotten flesh (and a spider's eye, which would be the end of it): that is eaten. */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void eatsRottenFleshToHeal(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.SPIDER_EYE, 2));
        c.getInventory().add(new ItemStack(Items.ROTTEN_FLESH, 4));
        c.setHealth(5);
        c.getFoodData().setFoodLevel(11);
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.getFoodData().getFoodLevel() >= 18 && c.getInventory().countItem(Items.SPIDER_EYE) == 2, "food " + c.getFoodData().getFoodLevel() + ", eyes " + c.getInventory().countItem(Items.SPIDER_EYE) + ", " + c.controller().option());
            finish(h, c);
        });
    }

    /** In a flooded tunnel, the open sea high above its mouth: out and up, not at the rock over its head with bare hands. */
    @GameTest(template = ARENA, timeoutTicks = 700, batch = "endgame-trek")
    public static void outOfTheTunnelIntoTheSea(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        BlockPos o = h.absolutePos(new BlockPos(3, 0, 5)).atY(120);
        var level = h.getLevel();
        for (BlockPos p : BlockPos.betweenClosed(o, o.offset(6, 17, 4))) {
            int x = p.getX() - o.getX(), y = p.getY() - o.getY(), z = p.getZ() - o.getZ();
            level.setBlock(p, (z == 2 && (y == 1 && x >= 1 && x <= 4 || x == 4 && y >= 1) ? Blocks.WATER : Blocks.STONE).defaultBlockState(), 2);
        }
        c.getInventory().clearContent();
        c.teleportTo(o.getX() + 1.5, o.getY() + 1, o.getZ() + 2.5);
        c.setAirSupply(140);
        h.onEachTick(() -> {
            c.controller().motor().tick();
            h.assertTrue(h.getTick() >= 600 || c.getHealth() > 10, "drowning at " + c.position().subtract(Vec3.atLowerCornerOf(o)) + " " + c.controller().motor().airLog);
        });
        h.runAtTickTime(600, () -> {
            BlockPos.betweenClosed(o, o.offset(6, 18, 4)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2));
            h.assertTrue(c.getAirSupply() > 200, "breathes at " + c.position().subtract(Vec3.atLowerCornerOf(o)));
            finish(h, c);
            h.succeed();
        });
    }

    /** The water it poured has made obsidian of the lava round its feet: up and out of it. */
    @GameTest(template = ARENA, timeoutTicks = 500, batch = "endgame-trek")
    public static void jumpsOutOfTheObsidian(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(5, 1, 5), new BlockPos(9, 3, 9))) {
            h.setBlock(p, p.getX() == 7 && p.getZ() == 7 && p.getY() > 1 ? Blocks.AIR : Blocks.OBSIDIAN);
        }
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(5, 4, 5), new BlockPos(9, 6, 9))) {
            h.setBlock(p, Blocks.AIR);
        }
        Vec3 in = h.absoluteVec(new Vec3(7.5, 2, 7.5));
        c.teleportTo(in.x, in.y, in.z);
        h.setBlock(new BlockPos(7, 2, 7), Blocks.OBSIDIAN);
        h.setBlock(new BlockPos(7, 3, 7), Blocks.WATER);
        c.setAirSupply(200);
        c.setAiEnabled(true);
        h.runAtTickTime(300, () -> {
            h.assertTrue(c.isAlive() && c.getAirSupply() > 200 && !h.getLevel().getBlockState(c.blockPosition()).is(Blocks.OBSIDIAN), "air " + c.getAirSupply() + " at " + h.relativePos(c.blockPosition()).toShortString() + " " + c.controller().idleWhy);
            finish(h, c);
            h.succeed();
        });
    }

    /** Two deep in the lava it dug into (soak: up and down in it for 144 ticks in full armour, and dead): out at the bank beside it. */
    @GameTest(template = ARENA, timeoutTicks = 200, batch = "endgame-trek")
    public static void upTheBankOutOfLava(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        String[][] rows = { // (y 1..5, z 5..9, x 5..9; s stone, l lava, o obsidian, . air)
                {"sssss", "sssll", "sssll", "sssss", "sssss"},
                {"sssss", "sslll", "sslll", "sssls", "sssss"},
                {"sssss", "ss.os", "ss.ol", "ssoos", "sssss"},
                {"sssss", "ss..s", "....s", "ss.ss", "sssss"},
                {"sssss", "s..ss", "....s", "s..ss", "s.sss"}};
        for (int y = 0; y < 6; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 5; x++) {
                    char k = y == 5 ? 's' : rows[y][z].charAt(x);
                    h.setBlock(new BlockPos(5 + x, y + 1, 5 + z), k == 's' ? Blocks.STONE : k == 'l' ? Blocks.LAVA : k == 'o' ? Blocks.OBSIDIAN : Blocks.AIR);
                }
            }
        }
        for (int x = 1; x <= 4; x++) {
            h.setBlock(new BlockPos(x, 3, 7), Blocks.STONE);
        }
        kit(c);
        Vec3 in = h.absoluteVec(new Vec3(7.5, 2.1, 7.5));
        c.teleportTo(in.x, in.y, in.z);
        c.setAiEnabled(true);
        var did = new StringBuilder();
        h.onEachTick(() -> {
            if (h.getTick() % 5 == 0) {
                Vec3 at = h.relativeVec(c.position());
                did.append(String.format(" | %d %.2f,%.2f,%.2f v%.2f hp%.0f %s", h.getTick(), at.x, at.y, at.z, c.getDeltaMovement().y, c.getHealth(), c.controller().idleWhy));
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(h.getTick() > 20 && c.isAlive() && !c.isInLava() && c.onGround(), "in the lava still" + did);
            finish(h, c);
        });
    }

    /** Deep down, the last pickaxe nearly gone and no wood for another: up while there is one, not by hand. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void upWhileThereIsAPickaxe(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.BREAD, 8), new ItemStack(Items.OAK_LOG, 16)}) {
            c.getInventory().add(s);
        }
        c.setAiEnabled(true);
        long[] worn = {0};
        h.onEachTick(() -> {
            var stage = c.controller().endgame().stage();
            if (worn[0] == 0 && h.getTick() > 60 && stage == com.rlclones.ai.Endgame.Stage.IRON) { // (well under way)
                worn[0] = h.getTick() + 1;
                for (ItemStack s : c.getInventory().items) {
                    if (s.is(Items.STONE_PICKAXE)) {
                        s.setDamageValue(31);
                    } else if (s.is(net.minecraft.tags.ItemTags.LOGS) || s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(Items.STICK)) {
                        s.setCount(0);
                    }
                }
            } else if (worn[0] > 0 && stage == com.rlclones.ai.Endgame.Stage.UP) {
                finish(h, c);
                h.succeed();
            }
            h.assertTrue(h.getTick() < (worn[0] == 0 ? 400 : worn[0] + 100), "still down there (worn at " + worn[0] + "): " + c.controller().option() + " " + c.controller().idleWhy + " " + c.controller().endgame().report());
        });
    }

    /** A long way from the spawner it knows and not a block left to get there with: some of the fortress it stands in. */
    @GameTest(template = ARENA, timeoutTicks = 1500, batch = "endgame-fort")
    public static void takesBlocksOfTheFortress(GameTestHelper h) {
        ClonePlayer c = byTheCage(h);
        BlockPos o = h.absolutePos(new BlockPos(3, 0, 5)).atY(120);
        for (BlockPos p : BlockPos.betweenClosed(o, o.offset(8, 4, 8))) {
            boolean room = p.getX() > o.getX() + 1 && p.getX() < o.getX() + 7 && p.getZ() > o.getZ() + 1 && p.getZ() < o.getZ() + 7 && p.getY() > o.getY();
            h.getLevel().setBlock(p, (room ? Blocks.AIR : Blocks.NETHER_BRICKS).defaultBlockState(), 2);
        }
        int[] most = {0};
        h.onEachTick(() -> {
            if (h.getTick() == 40) {
                c.getInventory().clearContent();
                c.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
                c.teleportTo(o.getX() + 4.5, o.getY() + 1, o.getZ() + 4.5);
            }
            c.controller().endgame().rodsTick(h.getLevel().getGameTime());
            c.controller().motor().tick();
            most[0] = Math.max(most[0], c.getInventory().countItem(Items.NETHER_BRICKS));
        });
        h.succeedWhen(() -> {
            h.assertTrue(most[0] >= 20, "bricks " + most[0] + " (" + c.controller().endgame().report() + ")");
            BlockPos.betweenClosed(o, o.offset(8, 4, 8)).forEach(p -> h.getLevel().setBlock(p, Blocks.AIR.defaultBlockState(), 2));
            finish(h, c);
        });
    }

    /** Under the edge of a bank, the open air one step aside: up through it, not held under by a hair of the bank. */
    @GameTest(template = ARENA, timeoutTicks = 700, batch = "endgame-trek")
    public static void upBesideTheBank(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(2, 1, 5), new BlockPos(9, 6, 9))) {
            boolean pool = p.getZ() == 7 && p.getX() >= 4 && p.getX() <= 7 && (p.getY() == 2 || p.getY() == 3);
            boolean open = p.getZ() == 7 && p.getX() <= 5 && p.getX() >= 4 && p.getY() > 3;
            h.setBlock(p, pool ? Blocks.WATER : open ? Blocks.AIR : Blocks.STONE);
        }
        var in = h.absoluteVec(new net.minecraft.world.phys.Vec3(5.75, 2.15, 7.5));
        c.teleportTo(in.x, in.y, in.z);
        c.setAirSupply(140);
        h.onEachTick(() -> {
            c.controller().motor().tick();
            h.assertTrue(h.getTick() >= 600 || c.getAirSupply() > 0, "out of air at " + h.relativeVec(c.position()) + " " + c.controller().motor().airLog);
        });
        h.runAtTickTime(600, () -> {
            finish(h, c);
            h.succeed();
        });
    }

    /** An empty bucket, and no water it ever saw: off to look for some (soak: strolled about for 25000 ticks with the diamond pickaxe). */
    @GameTest(template = ARENA, timeoutTicks = 6000, batch = "endgame-water")
    public static void looksForWaterForThePortal(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        kit(c);
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.LAVA_BUCKET) /* (that has to be emptied first) */, new ItemStack(Items.FLINT_AND_STEEL), new ItemStack(Items.COBBLESTONE, 64)}) {
            c.getInventory().add(s);
        }
        BlockPos up = c.controller().endgame().dryLand(c.blockPosition());
        c.teleportTo(up.getX() + 0.5, up.getY(), up.getZ() + 0.5);
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.getInventory().countItem(Items.WATER_BUCKET) > 0, "a bucket of water (" + c.controller().option() + " at " + c.blockPosition().toShortString() + " from " + up.toShortString() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
            CloneGameTests.clearBases(h);
        });
    }

    /** Shot at and badly hurt, with blocks and bread: a cell of its own, and a meal in it, instead of running with its back to the bow. */
    @GameTest(template = ARENA, timeoutTicks = 1500, batch = "endgame-cell")
    public static void healsBehindItsOwnWalls(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_SWORD), new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.COBBLESTONE, 32), new ItemStack(Items.BREAD, 6)}) {
            c.getInventory().add(s);
        }
        c.setHealth(8);
        c.getFoodData().setFoodLevel(14);
        c.setAiEnabled(true);
        var archer = h.spawn(net.minecraft.world.entity.EntityType.SKELETON, new Vec3(12.5, 2, 7.5));
        archer.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        archer.setTarget(c);
        var did = new StringBuilder();
        boolean[] cell = {false};
        h.onEachTick(() -> {
            cell[0] |= c.controller().endgame().report().contains("four walls");
            if (h.getTick() % 40 == 0 && h.getTick() < 700) {
                did.append(" | ").append(h.getTick()).append(' ').append(c.controller().option()).append(' ').append(c.controller().idleWhy).append(String.format(" hp %.0f", c.getHealth())).append(archer.getTarget() == c ? " aimed" : "").append(' ').append(c.controller().endgame().holdsGround());
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && cell[0] && c.getHealth() >= 17, "healed in a cell (" + cell[0] + ", health " + c.getHealth() + ")" + did);
            archer.discard();
            finish(h, c);
        });
    }

    /** Under the edge of a cliff it is out in the open; further in, and at the bottom of its own shaft's tunnel, it is not (soak: in and out under the edge for thousands of ticks, "up" and "to the water"). */
    @GameTest(template = ARENA, timeoutTicks = 100, batch = "endgame-depth")
    public static void knowsWhenItIsOut(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        BlockPos at = c.controller().endgame().dryLand(c.blockPosition()).above(40);
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-8, -1, -8), at.offset(8, 12, 8))) {
            h.getLevel().setBlockAndUpdate(p, (p.getY() < at.getY() || p.getY() == at.getY() + 12 && p.getX() > at.getX() && !p.equals(at.offset(6, 12, 3)) ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        }
        for (int y = 0; y <= 12; y++) { // a steep slope three steps from where it is furthest in: no way out for that
            for (int dz = -3; dz <= 3; dz += 3) {
                h.getLevel().setBlockAndUpdate(at.offset(2, y, dz), (y < 5 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
            }
        }
        double[] depth = new double[3];
        for (int i = 0; i < 3; i++) {
            c.teleportTo(at.getX() + i * 3 - 1.5 + (i > 0 ? 1 : 0), at.getY(), at.getZ() + 0.5);
            depth[i] = c.controller().endgame().depth();
        }
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-8, -1, -8), at.offset(8, 12, 8))) {
            h.getLevel().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
        }
        h.assertTrue(depth[0] <= 1 && depth[1] <= 1 && depth[2] > 10, "out, out under the edge, and in: " + java.util.Arrays.toString(depth));
        finish(h, c);
        h.succeed();
    }

    /** The first night, out of doors with nothing on: into the ground with a lid on it, and out again in the morning. */
    @GameTest(template = ARENA, timeoutTicks = 3000, batch = "endgame-night")
    public static void sitsOutTheNightInAHole(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        var level = h.getLevel();
        long before = level.getDayTime();
        level.setDayTime(before - before % 24000L + 14000L);
        BlockPos at = c.controller().endgame().dryLand(c.blockPosition());
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-6, -6, -6), at.offset(6, 6, 6))) {
            level.setBlockAndUpdate(p, (p.getY() < at.getY() ? Blocks.DIRT : Blocks.AIR).defaultBlockState());
        }
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.BREAD, 4));
        c.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        c.setAiEnabled(true);
        boolean[] hid = {false};
        h.succeedWhen(() -> {
            BlockPos feet = c.blockPosition();
            if (!hid[0] && h.getTick() > 600) {
                h.assertTrue(feet.getY() == at.getY() - 3 && level.getBlockState(feet.above(2)).is(Blocks.DIRT) && c.controller().endgame().holdsGround(),
                        "three down with a lid on (" + feet.getY() + " of " + at.getY() + ", " + level.getBlockState(feet.above(2)) + ", " + c.controller().option() + " " + c.controller().endgame().report() + ")");
                hid[0] = true;
                level.setDayTime(before - before % 24000L + 24500L);
            }
            h.assertTrue(hid[0] && feet.getY() >= at.getY() - 1 && c.isAlive(), "out again by day (" + feet.getY() + " of " + at.getY() + ", " + c.controller().option() + " " + c.controller().idleWhy + ")");
            level.setDayTime(before);
            finish(h, c);
        });
    }

    /** Starving in a cave, no pickaxe, no staircase known: up into the open by hand, on dry land. */
    @GameTest(template = ARENA, timeoutTicks = 5000, batch = "endgame-hungry")
    public static void starvingItComesUp(GameTestHelper h) {
        CloneGameTests.clearBases(h);
        ClonePlayer c = corridor(h);
        BlockPos at = c.controller().endgame().dryLand(c.blockPosition()).below(12);
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, 3, 3))) {
            boolean in = Math.abs(p.getX() - at.getX()) < 3 && Math.abs(p.getZ() - at.getZ()) < 3 && p.getY() >= at.getY() && p.getY() < at.getY() + 3;
            h.getLevel().setBlockAndUpdate(p, (in ? Blocks.AIR : Blocks.STONE).defaultBlockState());
        }
        c.getInventory().clearContent();
        c.getInventory().add(new ItemStack(Items.COBBLESTONE, 40));
        c.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        c.getFoodData().setFoodLevel(3);
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && h.getLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getBlockX(), c.getBlockZ()) - c.getBlockY() <= 1 /* (a tree over it is no roof) */ && !c.blockPosition().closerThan(at, 5), "out in the open (" + c.controller().option() + " at " + c.blockPosition().toShortString() + " from " + at.toShortString() + ", food "
                    + c.getFoodData().getFoodLevel() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** On the way down with raw meat: a furnace put down where it is, and the meat cooked before it goes on. */
    @GameTest(template = ARENA, timeoutTicks = 2400, batch = "endgame-trek")
    public static void cooksItsMeatDownThere(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(1, 1, 5), new BlockPos(13, 12, 9))) {
            h.setBlock(p, p.getZ() == 7 && (p.getY() == 2 || p.getY() == 3) && p.getX() <= 7 ? Blocks.AIR : p.getY() == 1 ? Blocks.OBSIDIAN : Blocks.STONE);
        }
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_PICKAXE, 1), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.COAL, 4), new ItemStack(Items.COBBLESTONE, 40),
                new ItemStack(Items.BEEF, 3), new ItemStack(Items.MUTTON, 2), new ItemStack(Items.OAK_LOG, 16)}) {
            c.getInventory().add(s);
        }
        c.setAiEnabled(true);
        h.succeedWhen(() -> {
            h.assertTrue(c.getInventory().countItem(Items.COOKED_BEEF) + c.getInventory().countItem(Items.COOKED_MUTTON) >= 5, "cooked " + c.getInventory().countItem(Items.COOKED_BEEF) + " and " + c.getInventory().countItem(Items.COOKED_MUTTON)
                    + " (" + c.controller().option() + ", " + c.controller().endgame().report() + ")");
            finish(h, c);
        });
    }

    /** Nothing of diamond before the pickaxe that digs obsidian. */
    @GameTest(template = ARENA, timeoutTicks = 60, batch = "endgame-trek")
    public static void diamondsAreForThePickaxe(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        c.getInventory().clearContent();
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.CRAFTING_TABLE), new ItemStack(Items.STICK, 8),
                new ItemStack(Items.DIAMOND, 2)}) {
            c.getInventory().add(s);
        }
        var access = h.getLevel().registryAccess();
        var two = com.rlclones.ai.Crafting.plan(c);
        h.assertTrue(two == null || !net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(two.getResultItem(access).getItem()).getPath().startsWith("diamond"), "of two diamonds " + (two == null ? "" : two.getResultItem(access)));
        c.getInventory().add(new ItemStack(Items.DIAMOND, 2));
        var four = com.rlclones.ai.Crafting.plan(c);
        h.assertTrue(four != null && four.getResultItem(access).is(Items.DIAMOND_PICKAXE), "of four " + (four == null ? "nothing" : four.getResultItem(access)));
        finish(h, c);
        h.succeed();
    }

    /** Somebody's staircase leads through the rock at the height of its head: another way through (soak: a new plan every tick for 42000 ticks, all of them through the same tread). */
    @GameTest(template = ARENA, timeoutTicks = 900, batch = "endgame-trek")
    public static void roundTheTreadsOfAStaircase(GameTestHelper h) { // (no clearBases: the portal of a test beside it went with them)
        ClonePlayer c = corridor(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(4, 1, 5), new BlockPos(9, 8, 9))) {
            h.setBlock(p, Blocks.STONE);
        }
        BlockPos top = h.absolutePos(new BlockPos(7, 6, 5));
        var stairs = com.rlclones.clone.Bases.get(h.getLevel().getServer()).addStaircase(h.getLevel().dimension(), top, net.minecraft.core.Direction.SOUTH);
        stairs.end = top.relative(net.minecraft.core.Direction.SOUTH, 4).below(4);
        h.assertTrue(com.rlclones.clone.Bases.get(h.getLevel().getServer()).isStairTread(h.getLevel().dimension(), h.absolutePos(new BlockPos(6, 3, 7))), "a tread in the way");
        trek(h, c, new BlockPos(12, 2, 7), 1);
    }

    /** Slid off the middle of the block it digs away under itself: into the hole all the same. */
    @GameTest(template = ARENA, timeoutTicks = 400, batch = "endgame-trek")
    public static void digsDownFromTheRim(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(1, 1, 5), new BlockPos(13, 6, 9))) {
            h.setBlock(p, p.getY() == 1 ? Blocks.OBSIDIAN : Blocks.STONE);
        }
        var top = h.absoluteVec(new net.minecraft.world.phys.Vec3(5.5, 7, 7.5));
        c.teleportTo(top.x, top.y, top.z);
        h.runAtTickTime(6, () -> c.teleportTo(top.x - 0.59, top.y, top.z + 0.59));
        trek(h, c, new BlockPos(5, 4, 7), 0.6);
        h.runAtTickTime(150, () -> h.assertTrue(c.getY() < top.y - 1.5, "still up there at " + h.relativeVec(c.position())));
    }

    /** Down through solid rock. */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "endgame-trek")
    public static void digsItsWayDown(GameTestHelper h) {
        ClonePlayer c = corridor(h);
        for (int x = 1; x <= 13; x++) {
            for (int z = 5; z <= 9; z++) {
                for (int y = 1; y <= 6; y++) {
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.OBSIDIAN : Blocks.STONE);
                }
            }
        }
        var top = h.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 7, 7.5));
        c.teleportTo(top.x, top.y, top.z);
        trek(h, c, new BlockPos(9, 2, 7), 1);
    }

    // ------------------------------------------------------------------ the long road, a stage at a time (soak.flag: "stage nether")

    private static void kit(ClonePlayer c) {
        var inv = c.getInventory();
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        for (ItemStack s : new ItemStack[]{new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.STONE_PICKAXE),
                new ItemStack(Items.GOLDEN_BOOTS), new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 64), new ItemStack(Items.ARROW, 64), new ItemStack(Items.COOKED_BEEF, 48), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.COBBLESTONE, 64),
                new ItemStack(Items.CRAFTING_TABLE), new ItemStack(Items.TORCH, 32), new ItemStack(Items.OAK_LOG, 16)}) {
            inv.add(s);
        }
        if (CloneGameTests.soakLine("nobow") != null) { // (as they come from nothing: no bow, and a stone axe)
            inv.clearOrCountMatchingItems(s -> s.is(Items.BOW) || s.is(Items.ARROW) || s.is(Items.DIAMOND_SWORD), -1, inv);
            inv.add(new ItemStack(Items.STONE_AXE));
        }
        c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
    }

    /** Where a stage begins: at home by the portal ("nether"), on fresh land with an iron pickaxe ("dig") or with nothing at all, and no portal ("scratch"), some way from a stronghold ("eyes") or at home ("trip"), on the platform in the End. */
    private static void start(ClonePlayer c, String stage, int i) {
        var server = c.getServer();
        var over = server.overworld();
        var bag = c.getInventory();
        if (stage.equals("dig")) {
            bag.clearContent();
            for (ItemStack s : new ItemStack[]{new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.STONE_SWORD), new ItemStack(Items.BREAD, 16),
                    new ItemStack(Items.OAK_PLANKS, 32), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.CRAFTING_TABLE), new ItemStack(Items.TORCH, 16)}) {
                bag.add(s);
            }
            land(c, over, 103000 + i % 4 * 150, 100000 + i / 4 * 150);
        } else if (stage.equals("archer")) { // next to nothing on, at night, a skeleton fourteen blocks off: each of them its own
            bag.clearContent();
            for (ItemStack s : new ItemStack[]{new ItemStack(Items.STONE_SWORD), new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.COBBLESTONE, 32), new ItemStack(Items.BREAD, 6)}) {
                bag.add(s);
            }
            if (CloneGameTests.soakLine("shield") != null) {
                c.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            c.setHealth(10);
            c.getFoodData().setFoodLevel(12);
            over.setDayTime(14000);
            land(c, over, 103000 + i % 8 * 150, 100000 + i / 8 * 150);
            BlockPos far = over.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.blockPosition().offset(i % 2 == 0 ? 14 : 0, 0, i % 2 == 0 ? 0 : 14));
            var archer = (net.minecraft.world.entity.Mob) (CloneGameTests.soakLine("creeper") != null ? net.minecraft.world.entity.EntityType.CREEPER : net.minecraft.world.entity.EntityType.SKELETON).spawn(over, far, net.minecraft.world.entity.MobSpawnType.COMMAND);
            if (archer instanceof net.minecraft.world.entity.monster.RangedAttackMob) {
                archer.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            }
            archer.setPersistenceRequired();
            archer.setTarget(c);
        } else if (stage.equals("scratch")) {
            bag.clearContent();
            land(c, over, 103000 + i % 4 * 3, 100000 + i / 4 * 3);
        } else if (stage.equals("craft")) {
            bag.clearContent();
            ItemStack worn = new ItemStack(Items.IRON_PICKAXE);
            worn.setDamageValue(120 + i * 15);
            for (ItemStack s : new ItemStack[]{worn, new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.BLAZE_ROD, 4), new ItemStack(Items.ENDER_PEARL, 5), new ItemStack(Items.ENDER_EYE, 8), new ItemStack(Items.DIAMOND_SWORD),
                    new ItemStack(Items.COOKED_BEEF, 20), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 40)}) {
                bag.add(s);
            }
            if (i % 2 == 0) {
                for (var junk : new net.minecraft.world.item.Item[]{Items.COBBLED_DEEPSLATE, Items.NETHERRACK, Items.SOUL_SAND, Items.RAW_COPPER, Items.REDSTONE, Items.LAPIS_LAZULI, Items.GRAVEL, Items.DIRT, Items.WARPED_NYLIUM, Items.WARPED_ROOTS, Items.WARPED_FUNGUS, Items.TUFF, Items.DIORITE, Items.ANDESITE, Items.GRANITE, Items.ROTTEN_FLESH, Items.BONE, Items.STRING, Items.GUNPOWDER, Items.NETHER_BRICKS, Items.BLACKSTONE, Items.BASALT, Items.GOLD_NUGGET, Items.QUARTZ, Items.COAL, Items.RAW_IRON}) {
                    bag.add(new ItemStack(junk, 20));
                }
            }
            if (i / 2 % 2 == 0) {
                bag.add(new ItemStack(Items.CRAFTING_TABLE));
            }
            land(c, over, 103000 + i % 4 * 150, 100000 + i / 4 * 150);
        } else if (stage.equals("pearls")) {
            bag.add(new ItemStack(Items.BLAZE_ROD, 7));
            var nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
            BlockPos wood = nether.findClosestBiome3d(b -> b.is(net.minecraft.world.level.biome.Biomes.WARPED_FOREST), new BlockPos(0, 60, 0), 3000, 32, 64).getFirst();
            com.rlclones.RLClones.LOGGER.info("QUEST-TRACE warped forest at {}", wood);
            BlockPos at = wood.offset(-90 + i, 0, 0).atY(40);
            nether.getChunk(at);
            while (at.getY() < 110 && !(nether.getBlockState(at).isAir() && nether.getBlockState(at.above()).isAir() && nether.getBlockState(at.below()).isSolid())) {
                at = at.above();
            }
            c.teleportTo(nether, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        } else if (stage.equals("eyes")) {
            bag.add(new ItemStack(Items.ENDER_EYE, 16));
            BlockPos hold = over.findNearestMapStructure(net.minecraft.tags.StructureTags.EYE_OF_ENDER_LOCATED, BlockPos.ZERO, 100, false);
            land(c, over, hold.getX() + 350 + i * 8, hold.getZ() + 250);
        } else if (stage.equals("trip")) { // the whole way there from home, with what they come back from the Nether with
            bag.items.replaceAll(s -> s.is(Items.DIAMOND_PICKAXE) ? new ItemStack(Items.STONE_PICKAXE) : s);
            bag.add(new ItemStack(Items.STONE_PICKAXE));
            bag.add(new ItemStack(Items.ENDER_EYE, 13));
            land(c, over, i * 4, 40);
        } else if (stage.equals("end")) {
            bag.add(new ItemStack(Items.ARROW, 64));
            bag.add(new ItemStack(Items.COBBLESTONE, 64));
            var end = server.getLevel(net.minecraft.world.level.Level.END);
            net.minecraft.server.level.ServerLevel.makeObsidianPlatform(end);
            c.teleportTo(end, 99.5 + i % 3, 49, 0.5 + i / 3 % 3, 90, 0);
        }
    }

    /** On the open ground, so that who comes home gets on from there (a test's own box has walls of barrier: thirteen eyes in the bag, and no way out). */
    private static BlockPos portalOutdoors(net.minecraft.server.level.ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        BlockPos foot = new BlockPos(x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        for (BlockPos p : BlockPos.betweenClosed(foot.offset(-4, -1, -2), foot.offset(4, 6, 7))) {
            level.setBlockAndUpdate(p, (p.getY() < foot.getY() ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
        }
        for (int i = -1; i <= 2; i++) {
            for (int y = -1; y <= 3; y++) {
                if (i == -1 || i == 2 || y == -1 || y == 3) {
                    level.setBlockAndUpdate(foot.offset(i, y, 0), Blocks.OBSIDIAN.defaultBlockState());
                }
            }
        }
        level.setBlockAndUpdate(foot, Blocks.FIRE.defaultBlockState());
        return foot;
    }

    private static void land(ClonePlayer c, net.minecraft.server.level.ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        c.teleportTo(level, x + 0.5, y, z + 0.5, 0, 0);
    }

    /** Not a test: how far geared clones get from a stage on, told by the QUEST lines of the log. Only with "stage ..." in soak.flag. */
    @GameTest(template = ARENA, timeoutTicks = 200000, batch = "endgame-soak")
    public static void endgameSoak(GameTestHelper h) {
        String line = CloneGameTests.soakLine("stage (archer|scratch|dig|craft|nether|pearls|eyes|trip|end)");
        if (line == null) {
            h.succeed();
            return;
        }
        String stage = line.substring(6);
        String n = CloneGameTests.soakLine("clones \\d{1,4}");
        String t = CloneGameTests.soakLine("\\d{3,7}");
        int clones = n == null ? 4 : Integer.parseInt(n.substring(7));
        int ticks = t == null ? 24000 : Integer.parseInt(t);
        var players = h.getLevel().getServer().getPlayerList();
        players.setViewDistance(10);
        players.setSimulationDistance(10);
        h.getLevel().getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        var spawning = h.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING); // (off on a GameTest server)
        spawning.set(!stage.equals("archer"), h.getLevel().getServer());
        CloneGameTests.clearBases(h);
        BlockPos home = stage.equals("nether") ? portalOutdoors(h.getLevel(), 7, 38) : CloneGameTests.litPortal(h);
        if (!stage.equals("scratch")) {
            com.rlclones.clone.Bases.get(h.getLevel().getServer()).addPortal(net.minecraft.world.level.Level.OVERWORLD, home);
        }
        var all = new java.util.ArrayList<ClonePlayer>();
        for (int i = 0; i < clones; i++) {
            ClonePlayer c = CloneGameTests.clone(h, 5.5 + i % 3, 5.5 + i / 3 % 3, 0f, true);
            kit(c);
            if (stage.equals("nether")) {
                c.teleportTo(h.getLevel(), home.getX() - 1.5 + i % 4, home.getY(), home.getZ() + 2.5 + i / 4, 0, 0);
            }
            start(c, stage, i);
            all.add(c);
        }
        long[] clock = {System.nanoTime()};
        float[] health = new float[clones];
        var blows = new java.util.HashMap<ClonePlayer, java.util.ArrayDeque<String>>();
        var burnt = new java.util.HashMap<ClonePlayer, Long>();
        var dropped = new java.util.HashMap<ClonePlayer, Long>();
        var bows = new java.util.HashMap<ClonePlayer, String>();
        var shots = new java.util.HashMap<ClonePlayer, Integer>();
        com.rlclones.ai.Trek.trace = true;
        boolean rushed = CloneGameTests.soakLine("rushed") != null;
        h.startSequence().thenExecuteFor(ticks, () -> {
            clock[0] += 50_000_000L;
            long early = clock[0] - System.nanoTime();
            if (early < 0) {
                clock[0] -= early;
            } else if (!rushed) {
                try {
                    Thread.sleep(early / 1_000_000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            for (int i = 0; i < clones; i++) { // what killed it: the last blows
                ClonePlayer c = all.get(i);
                float now = c.isAlive() ? c.getHealth() : 0;
                if (c.isAlive() && c.isInLava() && burnt.put(c, h.getTick()) == null) {
                    com.rlclones.RLClones.LOGGER.info("QUEST-LAVA {} t={} hp={} at {} opt={} idle={} | {} | {}", c.getGameProfile().getName(), h.getTick(), (int) now, c.position(),
                            c.controller().option(), c.controller().idleWhy, c.controller().endgame().report(), c.controller().endgame().trekPath() + lavaMap(c));
                } else if (!c.isInLava() && burnt.getOrDefault(c, h.getTick()) < h.getTick() - 100) {
                    burnt.remove(c);
                }
                if (c.isAlive() && c.fallDistance > 7 && dropped.put(c, h.getTick()) == null) {
                    com.rlclones.RLClones.LOGGER.info("QUEST-FALL {} t={} hp={} at {} opt={} idle={} | {} | {}", c.getGameProfile().getName(), h.getTick(), (int) now, c.position(),
                            c.controller().option(), c.controller().idleWhy, c.controller().endgame().report(), c.controller().endgame().trekPath());
                } else if (c.onGround()) {
                    dropped.remove(c);
                }
                if (c.isAlive()) { // what became of its bow and arrows
                    String bow = c.getInventory().items.stream().filter(s -> s.is(Items.BOW)).map(s -> s.getDamageValue() + "/384").findFirst().orElse(c.getOffhandItem().is(Items.BOW) ? "off hand" : "");
                    int arrows = c.getInventory().countItem(Items.ARROW);
                    String had = bows.put(c, bow);
                    int before = shots.getOrDefault(c, arrows);
                    shots.put(c, arrows);
                    if (had != null && !had.isEmpty() && bow.isEmpty() || before - arrows > 8) {
                        com.rlclones.RLClones.LOGGER.info("QUEST-BOW {} t={} bow {} -> {} arrows {} -> {} opt={} idle={} hand {} | {}", c.getGameProfile().getName(), h.getTick(), had, bow, before, arrows,
                                c.controller().option(), c.controller().idleWhy, c.getMainHandItem(), c.controller().endgame().report());
                    }
                }
                if (now < health[i] - 0.4f) {
                    var last = blows.computeIfAbsent(c, k -> new java.util.ArrayDeque<>());
                    var by = c.getLastDamageSource();
                    var who = by == null ? null : by.getEntity();
                    last.add(String.format(java.util.Locale.ROOT, "%d %.0f>%.0f %s%s armour %d at %s: %s", h.getTick(), health[i], now, by == null ? "?" : by.getMsgId(),
                            who == null ? "" : String.format(java.util.Locale.ROOT, " %s %.1f away", who.getType().toShortString(), who.distanceTo(c)), c.getArmorValue(), c.blockPosition().toShortString() + " " + c.controller().option() + "/" + c.controller().action() + "/" + c.controller().idleWhy + " " + c.getMainHandItem().getItem() + (c.isBlocking() ? " shield up" : "") + " " + c.getOffhandItem().getItem(),
                            c.controller().endgame().report().split("lacks|\\|")[0].trim()));
                    if (last.size() > 14) {
                        last.poll();
                    }
                    if (now <= 0) {
                        com.rlclones.RLClones.LOGGER.info("QUEST-DEATH {}\n    {}", c.getGameProfile().getName(), String.join("\n    ", last));
                    }
                }
                health[i] = now;
            }
            if (h.getTick() % 40 == 0) {
                for (ClonePlayer c : all) {
                    if (h.getTick() % 600 != 0 && !(c.isAlive() && c.controller().endgame().holdsGround())) {
                        continue;
                    }
                    var cc = c.controller();
                    com.rlclones.RLClones.LOGGER.info("QUEST-TRACE t={} {} {} {} hp={} food={} opt={} idle={} rods={} pearls={} eyes={} gems={} iron={} armour={} | {}", h.getTick(), c.getGameProfile().getName(),
                            c.level().dimension().location().getPath(), c.isAlive() ? c.blockPosition().toShortString() : "DEAD", (int) c.getHealth(), c.getFoodData().getFoodLevel(),
                            cc.option() + "/" + cc.optionTicks() + " " + cc.recentOptions(), cc.idleWhy, c.getInventory().countItem(Items.BLAZE_ROD), c.getInventory().countItem(Items.ENDER_PEARL), c.getInventory().countItem(Items.ENDER_EYE), c.getInventory().countItem(Items.DIAMOND),
                            c.getInventory().countItem(Items.IRON_INGOT) + c.getInventory().countItem(Items.RAW_IRON), c.getArmorValue(),
                            cc.endgame().report() + (cc.endgame().stage() == com.rlclones.ai.Endgame.Stage.NONE ? " | crafts " + cc.crafting().trace() : "") + (cc.option() == com.rlclones.ai.strategy.Option.STAIRS ? " | stairs " + cc.stairs().debug + " " + cc.stairs().trace : "")
                                    + (cc.option() == com.rlclones.ai.strategy.Option.FARM ? " | farms " + cc.farming().debug() + " water " + cc.water().debug + " " + cc.water().buildingSpring() : ""));
                }
            }
        }).thenExecute(() -> {
            finish(h, all.toArray(new ClonePlayer[0]));
            players.setViewDistance(0);
            players.setSimulationDistance(0);
            spawning.set(false, h.getLevel().getServer());
        }).thenSucceed();
    }
}
