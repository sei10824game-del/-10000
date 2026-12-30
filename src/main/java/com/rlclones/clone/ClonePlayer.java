package com.rlclones.clone;

import com.mojang.authlib.GameProfile;
import com.rlclones.ai.CloneController;
import com.rlclones.ai.brain.Brain;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * A clone is a real {@link ServerPlayer}: same attributes, hunger, reach, mining speed, attack cooldown,
 * inventory, advancements and death rules as a human. The only difference is that its inputs come from
 * {@link CloneController} instead of a network client.
 */
public class ClonePlayer extends ServerPlayer {
    /** A clone mob whose body goes through blocks (a vex): the soul passes through them too (the player's own collision-off state is the spectator's). */
    public boolean phasing;
    /** A clone mob's hit box is its body's (the biggest of a chimera's): it stands where the body fits, not where a player does. Null = a player's. */
    @javax.annotation.Nullable
    public net.minecraft.world.entity.EntityDimensions bodyDims;

    @Override
    public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return bodyDims != null ? bodyDims : super.getDimensions(pose);
    }

    @Override
    public float getStandingEyeHeight(net.minecraft.world.entity.Pose pose, net.minecraft.world.entity.EntityDimensions dims) {
        return bodyDims != null ? bodyDims.height * 0.85f : super.getStandingEyeHeight(pose, dims);
    }

    @Override
    public boolean isSpectator() {
        return phasing || super.isSpectator();
    }

    private Brain brain;
    private final CloneController controller;
    private boolean aiEnabled = true;
    /** Clones of different teams fight each other; players count as {@link #DEFAULT_TEAM}. */
    public static final String DEFAULT_TEAM = "default";
    private String cloneTeam = DEFAULT_TEAM;
    /** Some clone was put in a team of its own since the game started: until then no two players can be rivals (outside a battle royale). */
    private static boolean teamsUsed;

    /** Can two players be foes at all: a battle royale, or teams. */
    public static boolean playersFight() {
        return teamsUsed || CloneManager.battleRoyaleOn();
    }

    public ClonePlayer(MinecraftServer server, ServerLevel level, GameProfile profile, Brain brain) {
        super(server, level, CloneProfiles.mark(profile));
        this.brain = brain;
        this.controller = new CloneController(this);
        this.setMaxUpStep(0.6F);
    }

    public String cloneTeam() {
        return cloneTeam;
    }

    /** The last clone of a team gone: nobody is a foe any more (set at once by {@link #setCloneTeam}, taken back here). */
    static void recountTeams(java.util.List<ServerPlayer> players) {
        teamsUsed = false;
        for (ServerPlayer p : players) {
            teamsUsed |= p instanceof ClonePlayer c && !c.cloneTeam.equals(DEFAULT_TEAM);
        }
    }

    public void setCloneTeam(String team) {
        this.cloneTeam = team == null || team.isBlank() ? DEFAULT_TEAM : team;
        teamsUsed |= !cloneTeam.equals(DEFAULT_TEAM);
    }

    public Brain getCloneBrain() {
        return brain;
    }

    public void setCloneBrain(Brain brain) {
        this.brain = brain;
    }

    public CloneController controller() {
        return controller;
    }

    /** Show every skin layer, like a player with default skin customisation. */
    public void showAllSkinLayers() {
        this.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
    }

    /** The packet that shows a player has no head rotation: one standing still would be seen with its head turned south until it next looks round. */
    @Override
    public void startSeenByPlayer(ServerPlayer viewer) {
        super.startSeenByPlayer(viewer);
        viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundRotateHeadPacket(this, (byte) net.minecraft.util.Mth.floor(getYHeadRot() * 256.0F / 360.0F)));
    }

    private Vec3 restsAt;
    private BlockState restsOn;

    /**
     * Standing still on a block that is still there, nothing pushing: the whole collision work would end where it began. It is left out, except on every eighth tick
     * (something may have been put into us) and wherever the block we stand in may do something to us.
     */
    @Override
    public void travel(Vec3 input) {
        if (waiting) {
            setDeltaMovement(Vec3.ZERO); // as a human's client does it. (Next to a chunk that is not there water does not carry: they sank and drowned)
            return;
        }
        Vec3 v = getDeltaMovement();
        boolean still = input.x == 0 && input.y == 0 && input.z == 0 && v.x == 0 && v.z == 0 && v.y <= 0 && v.y > -0.1 && !jumping && onGround() && fallDistance == 0
                && !isPassenger() && !getAbilities().flying && !isFallFlying() && !isNoGravity() && !phasing && mainSupportingBlockPos.isPresent();
        BlockState under = still ? level().getBlockState(mainSupportingBlockPos.get()) : null;
        if (still && under == restsOn && position().equals(restsAt) && (tickCount + getId()) % 8 != 0 && level().getBlockState(blockPosition()).isAir()) {
            return;
        }
        super.travel(input);
        restsAt = still && onGround() ? position() : null;
        restsOn = under;
    }

    /** Chunks around this clone kept alive while it stands in one, -1 = in none (CloneTicketMixin). */
    public int chunkTicket = -1;

    /** The land around is still being made. */
    private boolean waiting;
    private long madeAround;
    private net.minecraft.world.level.Level madeIn;

    /**
     * A human who comes to new country waits behind "Loading terrain". A clone began to think at once, and each look at a chunk that was still being made
     * stopped the whole server until it was. Two chunks around it have to be there (they stay: its ticket moves with it, so this is asked once a chunk).
     */
    private boolean landIsThere() {
        var here = chunkPosition();
        if (chunkTicket < 1 || madeIn == level() && madeAround == here.toLong()) {
            return true;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (serverLevel().getChunkSource().getChunkNow(here.x + dx, here.z + dz) == null) {
                    return false;
                }
            }
        }
        madeIn = level();
        madeAround = here.toLong();
        return true;
    }

    private int poseInputs = -1;

    /** Two collision checks every tick to see whether the body still fits: for a clone only when it moved to another block or does something else (and every fourth tick). */
    @Override
    protected void updatePlayerPose() {
        if (tickCount % 4 == 0 || poseInputs() != poseInputs) {
            super.updatePlayerPose();
            poseInputs = poseInputs();
        }
    }

    private int poseInputs() {
        int doing = getPose().ordinal() << 6 | (isShiftKeyDown() ? 1 : 0) | (isSwimming() ? 2 : 0) | (isFallFlying() ? 4 : 0) | (isSleeping() ? 8 : 0) | (isPassenger() ? 16 : 0) | (isAutoSpinAttack() ? 32 : 0);
        return blockPosition().hashCode() * 31 + doing;
    }

    private final java.util.Set<net.minecraft.world.level.block.state.BlockState> insideOf = new it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet<>();

    /** The game tells the advancements about every block the body is in, air too, every tick: once in ten seconds for each kind of block is enough. */
    @Override
    protected void onInsideBlock(net.minecraft.world.level.block.state.BlockState state) {
        if (tickCount % 200 == 0) {
            insideOf.clear();
        }
        if (insideOf.add(state)) {
            super.onInsideBlock(state);
        }
    }

    @Override
    public void tick() {
        if (this.tickCount % 10 == 0) {
            this.connection.resetPosition();
        }
        super.tick();
        if (this.isAlive() && !this.isRemoved()) {
            try {
                waiting = aiEnabled && !landIsThere();
                if (waiting) {
                    this.zza = 0;
                    this.xxa = 0;
                    this.setJumping(false);
                    this.setAirSupply(getMaxAirSupply()); // (it can take half a minute)
                } else if (aiEnabled) {
                    controller.tick();
                } else {
                    controller.passiveTick();
                }
            } catch (RuntimeException e) {
                CloneManager.reportError(this, e);
            }
        }
        this.doTick();
    }

    /** The synthetic client discards system chat packets. AI chat is delivered separately by Chat.deliver. */
    @Override
    public void sendSystemMessage(Component message, boolean bypassHiddenChat) {
        // Do not construct a packet which CloneConnection would immediately discard.
    }

    /** Called for every sound packet a human client at this position would have received. */
    public void hear(SoundEvent sound, double x, double y, double z, int entityId) {
        if (!this.isAlive() || this.isRemoved()) {
            return;
        }
        try {
            controller.hear(sound, x, y, z, entityId);
        } catch (RuntimeException e) {
            CloneManager.reportError(this, e);
        }
    }

    @Override
    public void makeStuckInBlock(net.minecraft.world.level.block.state.BlockState state, Vec3 speed) {
        super.makeStuckInBlock(state, speed);
        com.rlclones.ai.util.Sticky.felt(state.getBlock(), speed);
        caughtAt = level().getGameTime();
    }

    private long caughtAt = Long.MIN_VALUE / 2;

    /** Held fast by a web or the like just now. */
    public boolean caught() {
        return level().getGameTime() - caughtAt <= 1;
    }

    public boolean isAiEnabled() {
        return aiEnabled;
    }

    /** With AI disabled the clone still sees and learns by watching, but takes no actions of its own. */
    public void setAiEnabled(boolean enabled) {
        this.aiEnabled = enabled;
        if (!enabled) {
            this.zza = 0;
            this.xxa = 0;
            this.setJumping(false);
            this.setSprinting(false);
        }
    }

    /**
     * A human's fall distance / fall damage is computed when its client sends movement packets
     * ({@code doCheckFallDamage}); the server-side override is a no-op. Clones move on the server,
     * so route the physics callback to the same player code path: falls hurt, crits and elytra work.
     */
    @Override
    protected void checkFallDamage(double dy, boolean onGround, BlockState state, BlockPos pos) {
        this.doCheckFallDamage(this.getDeltaMovement().x, dy, this.getDeltaMovement().z, onGround);
    }

    /**
     * Through a portal. A human's client confirms the arrival (which ends the "changing dimension" state); a clone
     * has no client, so it confirms right away and then finds its feet in the new world.
     */
    @Override
    public net.minecraft.world.entity.Entity changeDimension(ServerLevel destination, net.minecraftforge.common.util.ITeleporter teleporter) {
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> from = this.level().dimension();
        net.minecraft.world.entity.Entity e;
        if (from == net.minecraft.world.level.Level.END && destination.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            // home from the End a player is taken out of the world until its client has shown the credits; nobody would ever bring a clone back
            net.minecraft.core.BlockPos bed = this.getRespawnDimension() == destination.dimension() ? this.getRespawnPosition() : null;
            net.minecraft.core.BlockPos home = destination.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    bed != null ? bed : destination.getSharedSpawnPos());
            this.teleportTo(destination, home.getX() + 0.5, home.getY(), home.getZ() + 0.5, this.getYRot(), this.getXRot());
            e = this;
        } else {
            e = super.changeDimension(destination, teleporter);
        }
        if (this.isChangingDimension()) {
            this.hasChangedDimension();
        }
        if (this.level().dimension() != from) {
            try {
                controller.onDimensionChanged(from);
            } catch (RuntimeException ex) {
                CloneManager.reportError(this, ex);
            }
        }
        return e;
    }

    @Override
    public void die(DamageSource source) {
        try {
            controller.onDeath(source);
        } catch (RuntimeException e) {
            CloneManager.reportError(this, e);
        }
        super.die(source);
        MinecraftServer server = this.getServer();
        if (server != null) {
            CloneManager.get(server).onCloneDied(this);
        }
    }

    @Nullable
    @Override
    public Component getTabListDisplayName() {
        return Component.literal("[AI] ").withStyle(ChatFormatting.AQUA).append(Component.literal(getGameProfile().getName()).withStyle(ChatFormatting.WHITE));
    }

    /** Clones do not shove one another off a bridge or a ledge (soak: one with eight blaze rods in the bag went into the lava sea, a friend beside it on the bridge). */
    /** The tick a blow was stopped by the shield. */
    public int shieldedAt = -1;

    /** Behind a shield nobody is pushed: a player's own client is never told of it, but a clone moves here (soak: off a bridge by shots it had stopped). */
    @Override
    public void knockback(double strength, double x, double z) {
        if (shieldedAt != tickCount) {
            super.knockback(strength, x, z);
        }
    }

    @Override
    public void push(net.minecraft.world.entity.Entity by) {
        if (by instanceof ClonePlayer c && (onBrink() || c.onBrink())) {
            return;
        }
        super.push(by);
    }

    private boolean onBrink() {
        return controller() != null && controller().endgame().onBrink();
    }
}
