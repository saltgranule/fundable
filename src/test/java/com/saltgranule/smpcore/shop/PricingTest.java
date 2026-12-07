package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.shop.PriceCalculator.Recipe;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PricingTest {

    @Test
    void craftedItemsUseCheapestRecipePlusMarkupAndSurviveCycles() {
        var recipes = List.of(
                new Recipe("IRON_INGOT", 1, List.of(List.of("RAW_IRON"))),                       // smelt
                new Recipe("IRON_BLOCK", 1, nine("IRON_INGOT")),                        // 9 ingots -> block
                new Recipe("IRON_INGOT", 9, List.of(List.of("IRON_BLOCK"))),                     // block -> 9 ingots (cycle)
                new Recipe("TORCH", 4, List.of(List.of("COAL", "CHARCOAL"), List.of("STICK"))),  // cheapest option wins
                new Recipe("STICK", 4, List.of(List.of("OAK_PLANKS"), List.of("OAK_PLANKS"))),
                new Recipe("OAK_PLANKS", 4, List.of(List.of("OAK_LOG"))),
                new Recipe("CHARCOAL", 1, List.of(List.of("OAK_LOG"))),
                new Recipe("BEACON", 1, List.of(List.of("NETHER_STAR"))));                       // unpriced ingredient
        var base = Map.of("RAW_IRON", 1000L, "COAL", 300L, "OAK_LOG", 200L);
        List<String> warnings = new ArrayList<>();

        Map<String, Long> prices = PriceCalculator.compute(base, recipes, 0.05, 0.35, warnings::add);

        assertEquals(1050, prices.get("IRON_INGOT"));        // smelting, not the block cycle
        assertEquals(9923, prices.get("IRON_BLOCK"));        // ceil(9 * 1050 * 1.05)
        assertEquals(53, prices.get("OAK_PLANKS"));          // ceil(200 * 1.05 / 4)
        assertEquals(28, prices.get("STICK"));               // ceil(106 * 1.05 / 4)
        assertEquals(210, prices.get("CHARCOAL"));           // cheaper than coal
        assertEquals(63, prices.get("TORCH"));               // ceil((210 + 28) * 1.05 / 4)
        assertFalse(prices.containsKey("BEACON"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void warnsWhenAHandSetPriceCanBeCraftedForLessThanItSells() {
        var recipes = List.of(new Recipe("WHITE_WOOL", 1, four("STRING")));
        List<String> warnings = new ArrayList<>();
        PriceCalculator.compute(Map.of("STRING", 10L, "WHITE_WOOL", 1000L), recipes, 0.05, 0.35, warnings::add);
        assertEquals(1, warnings.size());
    }

    static List<List<String>> nine(String m) { return java.util.Collections.nCopies(9, List.of(m)); }
    static List<List<String>> four(String m) { return java.util.Collections.nCopies(4, List.of(m)); }
}
