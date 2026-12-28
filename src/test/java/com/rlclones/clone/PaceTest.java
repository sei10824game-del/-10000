package com.rlclones.clone;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaceTest {
    @Test
    void noJobLosesItsTurnAndThreeInFourTicksAreFree() {
        int[] every = {8, 10, 20, 40, 80, 100, 200};
        for (int pace = 2; pace <= 4; pace++) {
            int thoughts = 0;
            for (long t = 0; t < 4000; t++) {
                boolean thinks = Pace.thinks(t, pace);
                thoughts += thinks ? 1 : 0;
                for (int n : every) {
                    assertTrue(thinks || t % n != 0, "every " + n + " ticks, at pace " + pace);
                }
                assertTrue(thinks || t % 20 != 7 && t % 100 != 50);
            }
            assertEquals(new int[]{2200, 1400, 1000}[pace - 2], thoughts, "at pace " + pace);
        }
    }

    @Test
    void theSlowestStillHasATurnForEachJobAndHalfASecondAtMostBetweenTwoThoughts() {
        int thoughts = 0;
        long last = 0;
        for (long t = 0; t < 4000; t++) {
            boolean thinks = Pace.thinks(t, 5);
            for (int n : new int[]{10, 20, 40, 80, 100, 200}) {
                assertTrue(thinks || t % n != 0, "every " + n + " ticks");
            }
            assertTrue(thinks || t % 20 != 7 && t % 100 != 50);
            if (thinks) {
                thoughts++;
                assertTrue(t - last <= 10);
                last = t;
            }
        }
        assertEquals(600, thoughts);
    }

    @Test
    void slowsStepByStepAndOnlyForACrowd() {
        assertEquals(1, Pace.next(1, 300, 40f), "keeps up: every tick");
        assertEquals(2, Pace.next(1, 300, 60f));
        assertEquals(5, Pace.next(4, 300, 200f));
        assertEquals(5, Pace.next(5, 300, 200f), "no slower than that");
        assertEquals(3, Pace.next(3, 300, 40f), "neither slow nor idle: as it is, no going to and fro");
        assertEquals(2, Pace.next(3, 300, 30f));
        assertEquals(1, Pace.next(4, 10, 200f), "a few clones are not what is slow");
    }
}
