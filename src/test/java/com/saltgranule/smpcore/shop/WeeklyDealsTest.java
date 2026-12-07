package com.saltgranule.smpcore.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WeeklyDealsTest {

    final List<String> pool = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");

    @Test
    void sameWeekSamePickNewWeekNewPick() {
        assertEquals(WeeklyDeals.pick(pool, 3, 4, 0.17, 0.47), WeeklyDeals.pick(pool, 3, 4, 0.17, 0.47), "survives restarts");
        assertNotEquals(WeeklyDeals.pick(pool, 3, 4, 0.17, 0.47), WeeklyDeals.pick(pool, 4, 4, 0.17, 0.47));
        for (long week = 0; week < 50; week++) {
            var picked = WeeklyDeals.pick(pool, week, 4, 0.17, 0.47);
            assertEquals(4, picked.size(), "no duplicates");
            picked.values().forEach(b -> assertTrue(b >= 0.17 && b <= 0.47, "bonus in range: " + b));
        }
        assertEquals(2, WeeklyDeals.pick(List.of("x", "y"), 1, 5, 0.17, 0.47).size(), "small pool");
    }
}
