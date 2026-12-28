package com.rlclones.entity;

import com.rlclones.ai.util.Sticky;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Invisible player-sized helper that is never added to the world. Clones use its navigation to run the
 * vanilla path finder (players have no path finder of their own); the resulting path is then walked with
 * ordinary player movement inputs.
 */
public class PathProxyEntity extends PathfinderMob {
    public PathProxyEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setNoAi(true);
        this.setInvisible(true);
        this.setSilent(true);
        this.setPathfindingMalus(SLOW_FLOOR, 1.5f);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MOVEMENT_SPEED, 0.1)
                .add(Attributes.FOLLOW_RANGE, 64.0);
    }

    /** The game's own judgement of a cell, but for what holds or slows us: round it if that is not much further. */
    private static final class Ways extends WalkNodeEvaluator {
        private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        @Override
        public BlockPathTypes getBlockPathType(BlockGetter level, int x, int y, int z, Mob mob) {
            BlockPathTypes type = super.getBlockPathType(level, x, y, z, mob);
            if (type != BlockPathTypes.WALKABLE) {
                return type;
            }
            return Sticky.at(level, at, x, y, z) ? BlockPathTypes.DANGER_OTHER // (as bad as eight blocks more)
                    : level.getBlockState(at.set(x, y - 1, z)).getBlock().getSpeedFactor() < 0.7f ? SLOW_FLOOR : type;
        }

        /** Not across the corner of a web: a shoulder in it is enough to be held. */
        @Override
        protected boolean isDiagonalValid(Node from, @Nullable Node a, @Nullable Node b, @Nullable Node to) {
            return super.isDiagonalValid(from, a, b, to) && a.type != BlockPathTypes.DANGER_OTHER && b.type != BlockPathTypes.DANGER_OTHER;
        }
    }

    /** Soul sand and the like underfoot. (No kind of its own for that in the game; cocoa pods, whose kind this is, cost nothing otherwise and hardly ever lie in the way.) */
    private static final BlockPathTypes SLOW_FLOOR = BlockPathTypes.COCOA;

    @Override
    protected PathNavigation createNavigation(Level level) {
        GroundPathNavigation nav = new GroundPathNavigation(this, level) {
            @Override
            protected PathFinder createPathFinder(int most) {
                this.nodeEvaluator = new Ways();
                this.nodeEvaluator.setCanPassDoors(true);
                return new PathFinder(this.nodeEvaluator, most);
            }
        };
        nav.setCanOpenDoors(true);
        nav.setCanPassDoors(true);
        nav.setCanFloat(true);
        return nav;
    }

    @Override
    public void tick() {
        // Never meant to exist in the world.
        this.discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
