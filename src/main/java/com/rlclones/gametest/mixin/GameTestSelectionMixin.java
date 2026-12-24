package com.rlclones.gametest.mixin;

import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.TestFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Development only (its config is passed by the gameTestServer run, the jar leaves this package out): runs a part of the game tests.
 * {@code -Drlclones.gameTestFilter=regex} keeps matching names, {@code -Drlclones.gameTestShard=i/n} the i-th of n parts. A batch is never split
 * between shards (its tests share before/after hooks), except the default one. {@code -Drlclones.gameTestRepeat=n} runs each kept test n times, each in a
 * batch of its own: the quick way to tell a flaky test from a broken one.
 */
@Mixin(GameTestRunner.class)
public abstract class GameTestSelectionMixin {
    @ModifyVariable(method = "groupTestsIntoBatches", at = @At("HEAD"), argsOnly = true)
    private static Collection<TestFunction> rlclones$select(Collection<TestFunction> all) {
        String filter = System.getProperty("rlclones.gameTestFilter", "");
        String[] shard = System.getProperty("rlclones.gameTestShard", "0/1").split("/");
        Pattern wanted = Pattern.compile(filter, Pattern.CASE_INSENSITIVE);
        int index = Integer.parseInt(shard[0]);
        int of = Integer.parseInt(shard[1]);
        int repeat = Integer.getInteger("rlclones.gameTestRepeat", 1);
        List<TestFunction> kept = all.stream().filter(t -> wanted.matcher(t.getTestName()).find())
                .filter(t -> Math.floorMod((t.getBatchName().equals("defaultBatch") ? t.getTestName() : t.getBatchName()).hashCode(), of) == index)
                .flatMap(t -> IntStream.range(0, repeat).mapToObj(i -> i == 0 ? t : new TestFunction(t.getBatchName() + "#" + i, t.getTestName(),
                        t.getStructureName(), t.getRotation(), t.getMaxTicks(), t.getSetupTicks(), t.isRequired(), t.getRequiredSuccesses(),
                        t.getMaxAttempts(), t::run))).toList();
        System.out.println("GameTest selection: " + kept.size() + " of " + all.size() + " (filter '" + filter + "', shard " + index + "/" + of + ")");
        return kept;
    }
}
