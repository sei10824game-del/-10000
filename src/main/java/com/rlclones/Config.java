package com.rlclones;

import net.minecraftforge.common.ForgeConfigSpec;

public final class Config {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue PARALLEL_BRAIN_SAVE;

    public static final ForgeConfigSpec.IntValue MAX_CLONES;
    public static final ForgeConfigSpec.BooleanValue OPS_ONLY;
    public static final ForgeConfigSpec.IntValue RESPAWN_DELAY;
    public static final ForgeConfigSpec.IntValue DESPAWN_DELAY;

    public static final ForgeConfigSpec.DoubleValue VIEW_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue FOV_HORIZONTAL;
    public static final ForgeConfigSpec.DoubleValue FOV_VERTICAL;
    public static final ForgeConfigSpec.BooleanValue DARKNESS_LIMITS_VISION;

    public static final ForgeConfigSpec.DoubleValue LEARNING_RATE;
    public static final ForgeConfigSpec.DoubleValue DISCOUNT;
    public static final ForgeConfigSpec.DoubleValue EXPLORATION;
    public static final ForgeConfigSpec.DoubleValue IMITATION_WEIGHT;
    public static final ForgeConfigSpec.IntValue REPLAY_UPDATES;

    public static final ForgeConfigSpec.BooleanValue ALLOW_BLOCK_BREAKING;
    public static final ForgeConfigSpec.BooleanValue WILDLIFE_TOPUP;
    public static final ForgeConfigSpec.DoubleValue ANIMAL_CAP_PER_CLONE;
    public static final ForgeConfigSpec.BooleanValue ALLOW_BLOCK_PLACING;
    public static final ForgeConfigSpec.BooleanValue CLONES_BLOCK_NIGHT_SKIP;
    public static final ForgeConfigSpec.IntValue CLONE_SIMULATION;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("clones");
        MAX_CLONES = b.comment("Maximum number of clones alive at the same time. 0 = unlimited.").defineInRange("maxClones", 0, 0, 1_000_000);
        OPS_ONLY = b.comment("Only operators may summon clones or toggle link / respawn.").define("opsOnly", false);
        RESPAWN_DELAY = b.comment("Ticks a dead clone waits before respawning (when respawn is ON).").defineInRange("respawnDelayTicks", 40, 1, 20 * 60);
        DESPAWN_DELAY = b.comment("Ticks a dead clone lingers before being removed for good (when respawn is OFF). Pressing P during this time still saves it.").defineInRange("despawnDelayTicks", 60, 1, 20 * 60);
        CLONES_BLOCK_NIGHT_SKIP = b.comment("If false, clones are ignored when checking whether enough players sleep to skip the night.").define("clonesBlockNightSkip", false);
        b.pop();

        b.push("vision");
        VIEW_DISTANCE = b.comment("Maximum distance (blocks) a clone can see an entity in full daylight.").defineInRange("viewDistance", 128.0, 4.0, 256.0);
        FOV_HORIZONTAL = b.comment("Horizontal field of view in degrees (a 16:9 screen at FOV 70 is about 102).").defineInRange("fovHorizontal", 102.0, 30.0, 180.0);
        FOV_VERTICAL = b.comment("Vertical field of view in degrees (the vanilla FOV setting).").defineInRange("fovVertical", 70.0, 30.0, 110.0);
        DARKNESS_LIMITS_VISION = b.comment("Dark targets are harder to see (like for a player without night vision).").define("darknessLimitsVision", true);
        b.pop();

        b.push("learning");
        LEARNING_RATE = b.comment("Base Q-learning rate.").defineInRange("learningRate", 0.25, 0.001, 1.0);
        DISCOUNT = b.comment("Discount factor per combat decision.").defineInRange("discount", 0.9, 0.0, 0.999);
        EXPLORATION = b.comment("Initial exploration rate (decays per state as it is visited).").defineInRange("exploration", 0.35, 0.0, 1.0);
        IMITATION_WEIGHT = b.comment("Weight of experience learned by watching other clones / players (1 = same as own experience).").defineInRange("imitationWeight", 0.8, 0.0, 1.0);
        REPLAY_UPDATES = b.comment("Experience-replay updates performed per real learning step.").defineInRange("replayUpdates", 4, 0, 64);
        b.pop();

        b.push("actions");
        ALLOW_BLOCK_BREAKING = b.comment("Clones may break blocks (chop trees, mine ores).").define("allowBlockBreaking", true);
        ANIMAL_CAP_PER_CLONE = b.comment("The world-wide animal cap (vanilla 10, times the loaded chunks / 289) is raised by this much for every clone: cap = 10 + 4 x clones x this (0 = leave it alone).").defineInRange("animalCapPerClone", 1.0, 0.0, 10.0);
        WILDLIFE_TOPUP = b.comment("Where clones go hungry: now and then a cow / pig / sheep / chicken grazes in near a clone that has fewer than 8 animals about (only while mob spawning is on).").define("wildlifeTopUp", true);
        ALLOW_BLOCK_PLACING = b.comment("Clones may place blocks (pillar up to escape).").define("allowBlockPlacing", true);
        b.pop();

        b.push("performance");
        CLONE_SIMULATION = b.comment("Chunks around a clone in which the world goes on (mobs, growth), at most the server's simulation distance. Two more are loaded: with 6 that is as far as a clone sees (128 blocks). Humans keep the server's distance. Most of what a clone costs is this.").defineInRange("cloneSimulationDistance", 6, 2, 32);
        PARALLEL_BRAIN_SAVE = b.comment("Compress detached brain snapshots on up to four workers. World and learning updates stay on the server thread.").define("parallelBrainSave", true);
        b.pop();
        SPEC = b.build();
    }

    private Config() {
    }

    /** Set by /rlclone limit; wins over the config file (which may still hold an old value such as 16). */
    private static Integer limitOverride;

    private static int rawLimit() {
        return limitOverride != null ? limitOverride : get(MAX_CLONES, 0);
    }

    /** Clone cap; 0 in the config means unlimited. */
    public static int cloneLimit() {
        int v = rawLimit();
        return v <= 0 ? Integer.MAX_VALUE : v;
    }

    /** Human readable clone cap for messages. */
    public static String cloneLimitLabel() {
        int v = rawLimit();
        return v <= 0 ? "\u221e" : Integer.toString(v);
    }

    /** Change the clone cap at runtime (0 = unlimited) and write it to the config file when it is loaded. */
    public static void setCloneLimit(int limit) {
        limitOverride = Math.max(0, limit);
        try {
            MAX_CLONES.set(limitOverride);
            MAX_CLONES.save();
        } catch (RuntimeException e) {
            // config not loaded (yet): the override still applies for this session
        }
    }

    /** Reads a config value, falling back to a default while the config is not loaded yet. */
    public static double get(ForgeConfigSpec.DoubleValue value, double fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static int get(ForgeConfigSpec.IntValue value, int fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static boolean get(ForgeConfigSpec.BooleanValue value, boolean fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }
}
