package com.saltgranule.smpcore.skills;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AbilitiesTest {

    final Abilities abilities = new Abilities(new Abilities.Settings(4_000, 2_000, 5, 20_000, 240_000));
    final UUID p = UUID.randomUUID();

    @Test
    void lengthGrowsWithLevelUpToTheMax() {
        assertEquals(2_000, abilities.length(0));
        assertEquals(2_000, abilities.length(4));
        assertEquals(3_000, abilities.length(5));
        assertEquals(12_000, abilities.length(50));
        assertEquals(20_000, abilities.length(500));
    }

    @Test
    void readyThenActivateThenCooldown() {
        assertEquals(0, abilities.activate(p, "pickaxe", "mining", 50, 0), "nothing starts without readying first");
        assertEquals(Abilities.Ready.READIED, abilities.ready(p, "pickaxe", "mining", 0));
        assertEquals(Abilities.Ready.ALREADY_READY, abilities.ready(p, "pickaxe", "mining", 1_000));
        assertEquals(0, abilities.activate(p, "pickaxe", "mining", 50, 5_000), "the ready window is over");

        abilities.ready(p, "pickaxe", "mining", 10_000);
        assertEquals(12_000, abilities.activate(p, "pickaxe", "mining", 50, 11_000));
        assertTrue(abilities.active(p, "mining", 22_999));
        assertFalse(abilities.active(p, "mining", 23_000));
        assertFalse(abilities.active(p, "woodcutting", 12_000), "abilities are separate");

        assertEquals(Abilities.Ready.TIRED, abilities.ready(p, "pickaxe", "mining", 100_000));
        assertEquals(240_000, abilities.cooldownLeft(p, "mining", 23_000), "the cooldown starts when the ability ends");
        assertEquals(Abilities.Ready.READIED, abilities.ready(p, "pickaxe", "mining", 263_000));
        assertEquals(Abilities.Ready.READIED, abilities.ready(p, "axe", "woodcutting", 100_000), "other abilities aren't tired");
    }
}
