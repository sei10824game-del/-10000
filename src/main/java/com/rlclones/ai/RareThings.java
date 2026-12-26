package com.rlclones.ai;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What every clone must notice at once wherever it looks and what there hardly ever is: creepers about to blow up, clouds of effects.
 * One pass over the level a tick for all clones together, instead of a search around each one.
 */
public record RareThings(long tick, List<Creeper> fuses, List<AreaEffectCloud> clouds) {
    private static final Map<ServerLevel, RareThings> LAST = new HashMap<>();

    /** The server has stopped: its levels go. */
    public static void forget() {
        LAST.clear();
    }

    static RareThings of(ServerLevel level) {
        RareThings last = LAST.get(level);
        long now = level.getGameTime();
        if (last == null || last.tick != now) {
            last = new RareThings(now, new ArrayList<>(0), new ArrayList<>(0));
            for (Entity e : level.getAllEntities()) {
                if (e instanceof Creeper c && (c.getSwellDir() > 0 || c.isIgnited())) {
                    last.fuses.add(c);
                } else if (e instanceof AreaEffectCloud c) {
                    last.clouds.add(c);
                }
            }
            LAST.put(level, last);
        }
        return last;
    }
}
