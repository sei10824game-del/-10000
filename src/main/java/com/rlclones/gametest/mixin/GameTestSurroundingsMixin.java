package com.rlclones.gametest.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Development only: the arenas lie deep in natural ground, and which ground depends on the order of the batches. Gravel over one and lava or water
 * beside it are turned to stone before the test starts, so they cannot come down between a shooter and the target, or flood the floor.
 */
@Mixin(GameTestInfo.class)
public abstract class GameTestSurroundingsMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "spawnStructure", at = @At("RETURN"))
    private void rlclones$solidGround(CallbackInfo ci) {
        BlockPos o = ((GameTestInfo) (Object) this).getStructureBlockPos();
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, 0, -3), o.offset(19, 44, 19))) {
            var state = level.getBlockState(p);
            if (state.getBlock() instanceof FallingBlock || !state.getFluidState().isEmpty()) {
                level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        // the arenas are dark: monsters would spawn in and around them, wander in or be heard inside (the longest arena is 66 blocks)
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.getEntitiesOfClass(Mob.class, new AABB(o).inflate(20).expandTowards(66, 0, 16), e -> e instanceof Enemy).forEach(Mob::discard);
    }
}
