package com.rlclones.ai.brain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpecialExperiencePersistenceTest {
    @Test void emptyEvidenceDoesNotChangeLegacySaveShape() {
        Brain brain = new Brain();
        assertFalse(brain.save().contains("specialExperience"));
        assertFalse(Brain.load(brain.save()).save().contains("specialExperience"));
    }

    @Test void learnedEvidenceSurvivesSaveLoad() {
        Brain brain = new Brain();
        brain.specialExperience.record("test:beam", "minecraft:husk", 4f);
        brain.specialExperience.record("test:beam", "minecraft:husk", 6f);
        var saved = brain.save();
        assertTrue(saved.contains("specialExperience"));
        Brain restored = Brain.load(saved);
        assertEquals(2, restored.specialExperience.hits("test:beam", "minecraft:husk"));
        assertEquals(5.0, restored.specialExperience.mean("test:beam", "minecraft:husk"), 0.0);
        assertTrue(restored.save().contains("specialExperience"));
    }
}
