package com.saltgranule.smpcore.skills;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RepairMathTest {

    @Test
    void repairRestoresAShareButNeverMoreThanMissing() {
        assertEquals(400, RepairMath.repaired(1000, 1600, 0.25, false));
        assertEquals(800, RepairMath.repaired(1000, 1600, 0.25, true), "Super Repair doubles it");
        assertEquals(10, RepairMath.repaired(10, 1600, 0.25, true), "only what's missing");
        assertEquals(0, RepairMath.repaired(0, 1600, 0.5, false));
    }

    @Test
    void salvageNeverReturnsMoreThanTheRecipe() {
        assertEquals(8, RepairMath.salvaged(8, 0, 528, 1.0), "a new chestplate at max level: all 8");
        assertEquals(4, RepairMath.salvaged(8, 0, 528, 0.5));
        assertEquals(2, RepairMath.salvaged(8, 264, 528, 0.5), "half worn, half share: a quarter");
        assertEquals(0, RepairMath.salvaged(3, 1500, 1561, 1.0), "nearly broken gives nothing");
        assertEquals(3, RepairMath.salvaged(3, 0, 1561, 5.0), "a share over 1 can't beat the recipe");
    }
}
