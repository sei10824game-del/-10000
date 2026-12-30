package com.rlclones.ai;

import com.rlclones.Config;
import com.rlclones.clone.ClonePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;

/**
 * R-23: low on air with the surface too far: put a door down on the floor next to us. A door does not hold water, so its
 * two cells are air; step in, breathe, break it again from inside and take it back.
 */
public final class DoorBreath {
    private static final int PLACE = 1, INSIDE = 2, BREAK = 4, PICKUP = 5;
    private final ClonePlayer self;
    private final Motor motor;
    private int stage;
    private BlockPos door;
    private BlockPos lastDoor;
    private int ticks;
    private long cooldownUntil;
    /** Doors put down for a breath (tests). */
    public int doorsPlaced;

    public DoorBreath(ClonePlayer self, Motor motor) {
        this.self = self;
        this.motor = motor;
    }

    public boolean busy() {
        return stage != 0;
    }

    private int doorSlot() {
        Inventory inv = self.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).is(ItemTags.WOODEN_DOORS)) {
                return i;
            }
        }
        return -1;
    }

    /** Water above the head: how far is the surface? */
    private int depth() {
        ServerLevel level = self.serverLevel();
        BlockPos p = BlockPos.containing(self.getEyePosition());
        int d = 0;
        while (d < 40 && level.getFluidState(p.above(d)).is(net.minecraft.tags.FluidTags.WATER)) {
            d++;
        }
        return d;
    }

    /** Water under the feet: how far is the bottom? */
    private int floor() {
        BlockPos p = self.blockPosition().below();
        int d = 0;
        while (d < 40 && self.level().getFluidState(p.below(d)).is(net.minecraft.tags.FluidTags.WATER)) {
            d++;
        }
        return d;
    }

    /** @return true while it has the clone's hands. */
    public boolean tick(long now) {
        ServerLevel level = self.serverLevel();
        if (stage == 0) {
            // a door of ours still standing in the water (put down earlier, never taken back: it is not in the bag any more) is gone to again
            boolean standing = lastDoor != null && level.getBlockState(lastDoor).is(net.minecraft.tags.BlockTags.DOORS)
                    && self.position().distanceToSqr(Vec3.atCenterOf(lastDoor)) < 14 * 14;
            if (now < cooldownUntil || !self.isInWater() || self.isPassenger() || self.isCreative() || doorSlot() < 0 && !standing
                    || self.getAirSupply() >= self.getMaxAirSupply() * 0.4 || self.hasEffect(MobEffects.WATER_BREATHING)
                    || !Config.get(Config.ALLOW_BLOCK_PLACING, true) && !standing || depth() <= Math.max(self.getAirSupply() / 8, floor()) /* (soak: from two blocks under the surface back down to the bottom with it, and drowned there) */) {
                return false;
            }
            ticks = 0;
            if (standing) {
                door = lastDoor;
                stage = INSIDE;
            } else {
                stage = PLACE;
            }
        }
        if (++ticks > (self.getAirSupply() <= 0 ? 60 : 400)) {
            reset(now);
            return false;
        }
        BlockPos feet = self.blockPosition();
        switch (stage) {
            case PLACE -> {
                if (!self.onGround()) {
                    motor.diveHard();
                    return true;
                }
                if (door == null) {
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        BlockPos c = feet.relative(d);
                        if (level.getBlockState(c.below()).isFaceSturdy(level, c.below(), Direction.UP)
                                && level.getBlockState(c).canBeReplaced() && level.getBlockState(c.above()).canBeReplaced()) {
                            int before = self.getInventory().selected;
                            Equipment.select(self, doorSlot());
                            self.setYRot(d.toYRot());
                            self.setYHeadRot(d.toYRot());
                            motor.useOnTopFace(c.below());
                            if (before < Inventory.getSelectionSize()) {
                                self.getInventory().selected = before;
                            }
                            if (level.getBlockState(c).is(net.minecraft.tags.BlockTags.DOORS)) {
                                door = c;
                                lastDoor = c;
                                doorsPlaced++;
                                stage = INSIDE;
                            }
                            return true;
                        }
                    }
                    reset(now); // no flat floor beside us
                    return false;
                }
            }
            case INSIDE -> {
                openDoor(level);
                motor.diveHard();
                motor.moveToward(Vec3.atBottomCenterOf(door));
                if (self.getAirSupply() >= self.getMaxAirSupply() * 0.9) {
                    stage = BREAK; // broken from inside, in the dry: out in the water it takes 5x as long
                }
            }
            case BREAK -> {
                if (level.getBlockState(door).isAir() || !level.getBlockState(door).is(net.minecraft.tags.BlockTags.DOORS)) {
                    motor.resetMining();
                    stage = PICKUP;
                    ticks = 340; // a few seconds to pick it up
                } else {
                    motor.mine(door);
                }
            }
            default -> {
                ItemEntity item = level.getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(4),
                        e -> e.getItem().is(ItemTags.WOODEN_DOORS)).stream().findFirst().orElse(null);
                if (item == null || ticks > 395) {
                    reset(now);
                    return false;
                }
                motor.diveHard();
                motor.moveToward(item.position());
            }
        }
        return true;
    }

    /** A door put down faces the one who placed it and its panel stands on that side, shut: the way in from where we stand is the panel. Opened, the way is free. */
    private void openDoor(ServerLevel level) {
        var st = level.getBlockState(door);
        if (st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock && st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)
                && !st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) && self.distanceToSqr(Vec3.atCenterOf(door)) < 9) {
            net.minecraft.world.phys.BlockHitResult hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(door), Direction.UP, door, false);
            self.gameMode.useItemOn(self, level, self.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }
    }

    private void reset(long now) {
        motor.resetMining();
        stage = 0;
        door = null;
        cooldownUntil = now + 200;
    }
}
