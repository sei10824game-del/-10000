package com.rlclones.clone;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/** Optional data-pack hints for modded bodies. Negative overrides win; no stale reload cache. */
public final class BodyCapabilities {
    private BodyCapabilities() {}
    private static TagKey<EntityType<?>> tag(String name) {
        return TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("rlclones", "body/" + name));
    }
    private record Flag(TagKey<EntityType<?>> yes, TagKey<EntityType<?>> no) {
        boolean read(Mob mob, boolean fallback) {
            var type = mob.getType();
            return !type.is(no) && (type.is(yes) || fallback);
        }
    }
    private static Flag flag(String yes, String no) { return new Flag(tag(yes), tag(no)); }
    private static final Flag FLIGHT=flag("flight","no_flight"), PHASE=flag("phase","no_phase"),
        BREATH=flag("water_breathing","no_water_breathing"), FIRE=flag("fire_safe","not_fire_safe"),
        FALL=flag("fall_safe","not_fall_safe"), SUN=flag("sun_sensitive","sun_safe"),
        WATER=flag("water_sensitive","water_safe"), NATIVE=flag("native_ai","no_native_ai");

    public static boolean flight(Mob b, boolean fallback) { return FLIGHT.read(b,fallback); }
    public static boolean phase(Mob b, boolean fallback) { return PHASE.read(b,fallback); }
    public static boolean breath(Mob b, boolean fallback) { return BREATH.read(b,fallback); }
    public static boolean fire(Mob b, boolean fallback) { return FIRE.read(b,fallback); }
    public static boolean fall(Mob b, boolean fallback) { return FALL.read(b,fallback); }
    public static boolean sun(Mob b, boolean fallback) { return SUN.read(b,fallback); }
    public static boolean water(Mob b, boolean fallback) { return WATER.read(b,fallback); }
    public static boolean nativeAttack(Mob b, boolean fallback) { return NATIVE.read(b,fallback); }
}
