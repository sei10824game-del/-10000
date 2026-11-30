package com.rlclones.ai;

import com.rlclones.clone.CloneManager;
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
        assertEquals(0f, CloneManager.localBreedingPriority(0, 0, 0));
        assertEquals(0f, CloneManager.localBreedingPriority(4, 1, 100));
        assertEquals(.15f, CloneManager.localBreedingPriority(5, 1, 100));
        assertEquals(.15f, CloneManager.localBreedingPriority(5, 0, 14));
        assertEquals(.50f, CloneManager.localBreedingPriority(5, 0, 15));
        assertEquals(.90f, CloneManager.localBreedingPriority(5, 0, 20));
        assertEquals(.95f, CloneManager.localBreedingPriority(5, 0, 40));
    }
}
