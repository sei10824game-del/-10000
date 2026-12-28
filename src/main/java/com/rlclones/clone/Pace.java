package com.rlclones.clone;

/** How often a clone at peace thinks: on one tick out of {@code pace}, by what the server can bear. */
public final class Pace {
    /** Fewer clones than this are not what makes a server slow. */
    private static final int CROWD = 64;
    private static final int SLOWEST = 5;

    private Pace() {
    }

    /**
     * Does a mind slowed to one tick in {@code pace} think on this one ({@code t}: game time and the clone's id)? On those that everything done once in 8, 10, 20, 40, 100...
     * ticks falls on, so nothing loses its turn: they are just a quarter of all. At the slowest what is done once in 8 waits for the next one, and they are a seventh.
     */
    public static boolean thinks(long t, int pace) {
        return t % 10 == 0 || t % 20 == 7 || pace < 5 && t % (pace <= 2 ? 2 : pace == 3 ? 4 : 8) == 0;
    }

    static int next(int pace, int clones, float tickMillis) {
        return clones < CROWD ? 1 : tickMillis > 45 ? Math.min(pace + 1, SLOWEST) : tickMillis < 38 ? Math.max(pace - 1, 1) : pace;
    }
}
