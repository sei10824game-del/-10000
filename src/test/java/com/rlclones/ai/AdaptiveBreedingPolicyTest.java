package com.rlclones.ai;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveBreedingPolicyTest {
    @Test void thresholdsAndDayCooldown() {
        assertEquals(24000, Breeding.COOLDOWN);
        assertEquals(16, Breeding.HUNGER_NEEDED);
        assertEquals(3, Breeding.FOOD_NEEDED);
        assertEquals(4, Breeding.FOOD_COST);
        assertEquals(64, Breeding.PARTNER_RANGE);
    }

    @Test void localFoodControlsPriority() {
        assertEquals(0f, BreedingPolicy.localPriority(0, 0, 0));
        assertEquals(0f, BreedingPolicy.localPriority(4, 1, 100));
        assertEquals(.15f, BreedingPolicy.localPriority(5, 1, 100));
        assertEquals(.15f, BreedingPolicy.localPriority(5, 0, 14));
        assertEquals(.50f, BreedingPolicy.localPriority(5, 0, 15));
        assertEquals(.90f, BreedingPolicy.localPriority(5, 0, 20));
        assertEquals(.95f, BreedingPolicy.localPriority(5, 0, 40));
    }
}
