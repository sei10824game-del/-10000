package com.rlclones.ai;

/** Pure settlement food policy, usable without loading Minecraft or server state. */
public final class BreedingPolicy {
    private BreedingPolicy() {}

    public static float localPriority(int population, int hungry, long foodItems) {
        if (population <= 0 || hungry * 4L >= population) return 0f;
        if (hungry > 0 || foodItems < population * 3L) return .15f;
        if (foodItems >= population * 8L) return .95f;
        if (foodItems >= population * 4L) return .90f;
        return .50f;
    }
}
