package com.rlclones.gametest;

import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/** Several of us against one strong enemy (ai/Pack). */
@GameTestHolder("rlclones_ground")
@PrefixGameTestTemplate(false)
public final class PackTests {
    private PackTests() {
    }

    /** Six with iron swords and no armour, one ravager: taken on in turns, and most of them live. */
    @GameTest(template = "arena", timeoutTicks = 1500, batch = "pack1")
    public static void takesTurnsOnAStrongOne(GameTestHelper h) {
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 0), new BlockPos(15, 6, 15))) {
            boolean shell = p.getY() == 1 || p.getX() == 0 || p.getZ() == 0 || p.getX() == 15 || p.getZ() == 15;
            h.setBlock(p, shell ? Blocks.BEDROCK : Blocks.AIR);
        }
        List<ClonePlayer> clones = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ClonePlayer c = CloneGameTests.clone(h, 2.5 + 2 * i, 2.5, 0f, false);
            c.getInventory().add(new ItemStack(Items.IRON_SWORD));
            clones.add(c);
        }
        Mob foe = EntityType.RAVAGER.create(h.getLevel());
        Vec3 at = h.absoluteVec(new Vec3(7.5, 2, 12.5));
        foe.moveTo(at.x, at.y, at.z, 180, 0);
        foe.setPersistenceRequired();
        h.getLevel().addFreshEntity(foe);
        clones.forEach(c -> c.setAiEnabled(true));
        int[] red = {0, 0};
        float[] was = {foe.getHealth()};
        h.onEachTick(() -> {
            if (foe.getHealth() < was[0]) {
                was[0] = foe.getHealth();
                red[0]++;
            }
        });
        h.succeedWhen(() -> {
            long alive = clones.stream().filter(LivingEntity::isAlive).count();
            String how = alive + " alive, it has " + (int) foe.getHealth() + ", blows that counted " + red[0] + ", " + clones.stream().map(c -> c.controller().pack().blows + "/" + c.controller().pack().leads).toList();
            h.assertTrue(alive >= 4, "most of them live: " + how);
            h.assertTrue(!foe.isAlive(), "it is beaten: " + how);
            h.assertTrue(clones.stream().mapToInt(c -> c.controller().pack().blows).sum() >= 10 && clones.stream().filter(c -> c.controller().pack().blows > 0).count() >= 2, "in turns: " + how);
            com.rlclones.RLClones.LOGGER.info("PACK t{} {}", h.getTick(), how);
            foe.discard();
            for (ClonePlayer c : clones) {
                CloneGameTests.finish(h, c);
            }
        });
    }

    private static void cave(GameTestHelper h) {
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 0), new BlockPos(15, 6, 15))) {
            boolean shell = p.getY() == 1 || p.getY() == 6 || p.getX() == 0 || p.getZ() == 0 || p.getX() == 15 || p.getZ() == 15;
            h.setBlock(p, shell ? Blocks.BEDROCK : Blocks.AIR);
        }
        com.rlclones.ai.Spawners.forgetAll();
    }

    /** Zombie after zombie out of a cage and no torch among us: the cage is broken, in the middle of the fight. */
    @GameTest(template = "arena", timeoutTicks = 2400, batch = "cage1")
    public static void breaksTheCageThatWearsUsDown(GameTestHelper h) {
        cave(h);
        BlockPos cage = new BlockPos(12, 2, 12);
        h.setBlock(cage, Blocks.SPAWNER);
        var spawner = (net.minecraft.world.level.block.entity.SpawnerBlockEntity) h.getBlockEntity(cage);
        var tag = spawner.saveWithoutMetadata();
        for (String k : List.of("MinSpawnDelay", "MaxSpawnDelay", "Delay")) {
            tag.putShort(k, (short) 60);
        }
        tag.putShort("SpawnCount", (short) 3);
        spawner.load(tag);
        spawner.setEntityId(EntityType.ZOMBIE, h.getLevel().random);
        List<ClonePlayer> clones = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ClonePlayer c = CloneGameTests.clone(h, 2.5 + 2 * i, 2.5, 0f, true);
            c.getInventory().add(new ItemStack(Items.IRON_SWORD));
            c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
            clones.add(c);
        }
        h.succeedWhen(() -> {
            h.assertTrue(!h.getBlockState(cage).is(Blocks.SPAWNER), "the cage goes: " + clones.stream().map(c -> c.isAlive() + " " + (int) c.getHealth() + " " + c.controller().option() + " " + c.controller().spawners().debug).toList());
            h.assertTrue(clones.stream().mapToInt(c -> c.controller().spawners().broken).sum() == 1, "by one of us");
            com.rlclones.RLClones.LOGGER.info("CAGE t{} alive {}", h.getTick(), clones.stream().filter(LivingEntity::isAlive).count());
            h.killAllEntities();
            for (ClonePlayer c : clones) {
                CloneGameTests.finish(h, c);
            }
        });
    }

    /** A cage that has done us no harm is left alone when there are no torches: it is not the first thing to do. */
    @GameTest(template = "arena", timeoutTicks = 500, batch = "cage2")
    public static void leavesAHarmlessCage(GameTestHelper h) {
        cave(h);
        BlockPos cage = new BlockPos(9, 2, 7);
        h.setBlock(cage, Blocks.SPAWNER);
        ClonePlayer c = CloneGameTests.clone(h, 5.5, 7.5, -90f, false);
        c.getInventory().add(new ItemStack(Items.IRON_SWORD));
        c.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        h.onEachTick(() -> {
            c.controller().spawners().tick(h.getLevel().getGameTime(), false);
            c.controller().motor().tick();
        });
        h.runAtTickTime(400, () -> {
            h.assertTrue(h.getBlockState(cage).is(Blocks.SPAWNER), "still there");
            CloneGameTests.finish(h, c);
            h.succeed();
        });
    }

    /** The cage the blaze rods come from is not dug away, whatever for; another one is. */
    @GameTest(template = "arena", timeoutTicks = 700, batch = "cage3")
    public static void keepsTheCageOfBlazes(GameTestHelper h) {
        BlockPos[] cages = {new BlockPos(7, 2, 9), new BlockPos(7, 2, 5)};
        EntityType<?>[] kinds = {EntityType.BLAZE, EntityType.ZOMBIE};
        for (int i = 0; i < 2; i++) {
            h.setBlock(cages[i], Blocks.SPAWNER);
            var cage = (net.minecraft.world.level.block.entity.SpawnerBlockEntity) h.getBlockEntity(cages[i]);
            cage.setEntityId(kinds[i], h.getLevel().random);
            var tag = cage.saveWithoutMetadata();
            tag.putShort("RequiredPlayerRange", (short) 0); // (nobody comes out)
            cage.load(tag);
        }
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        c.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
        boolean[] gone = {false};
        h.onEachTick(() -> {
            if (c.isAlive()) {
                gone[0] |= h.getTick() > 200 && h.getBlockState(cages[1]).isAir();
                c.controller().motor().mine(h.absolutePos(cages[h.getTick() > 200 ? 1 : 0]));
                c.controller().motor().tick();
            }
        });
        h.runAtTickTime(600, () -> {
            h.assertTrue(gone[0], "the one of zombies is dug away");
            h.assertTrue(h.getBlockState(cages[0]).is(Blocks.SPAWNER), "the one of blazes is still there");
            CloneGameTests.finish(h, c);
            h.succeed();
        });
    }

    /** The weapon goes by who is in front of it: Smite for the undead, the better blade for the rest, an axe where a shield is up. */
    @GameTest(template = "arena", timeoutTicks = 60, batch = "weapon")
    public static void takesTheWeaponThatFitsTheEnemy(GameTestHelper h) {
        ClonePlayer c = CloneGameTests.clone(h, 7.5, 7.5, 0f, false);
        ItemStack smite = new ItemStack(Items.STONE_SWORD);
        smite.enchant(net.minecraft.world.item.enchantment.Enchantments.SMITE, 5);
        c.getInventory().add(new ItemStack(Items.DIAMOND_SWORD));
        c.getInventory().add(smite);
        c.getInventory().add(new ItemStack(Items.WOODEN_AXE));
        java.util.function.Function<LivingEntity, net.minecraft.world.item.Item> against =
                foe -> c.getInventory().getItem(com.rlclones.ai.Equipment.bestWeaponSlot(c, foe)).getItem();
        var zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(9, 2, 9));
        var creeper = h.spawnWithNoFreeWill(EntityType.CREEPER, new BlockPos(5, 2, 9));
        h.assertTrue(against.apply(zombie) == Items.STONE_SWORD, "Smite against a zombie");
        h.assertTrue(against.apply(creeper) == Items.DIAMOND_SWORD, "the diamond sword against a creeper");
        ClonePlayer rival = CloneGameTests.clone(h, 5.5, 5.5, 0f, false);
        rival.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        rival.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
        h.succeedWhen(() -> {
            h.assertTrue(rival.isBlocking(), "the shield is up");
            h.assertTrue(against.apply(rival) == Items.WOODEN_AXE, "an axe against a shield");
            CloneGameTests.finish(h, c, rival);
        });
    }
}
