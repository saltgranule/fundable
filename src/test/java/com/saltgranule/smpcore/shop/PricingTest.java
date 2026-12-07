package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.shop.PriceCalculator.Recipe;
import com.saltgranule.smpcore.shop.SellPricing.Fatigue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PricingTest {

    static final long HOUR = 3_600_000;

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

    @Test
    void sellingDiminishesAndRecovers() {
        var pricing = new SellPricing(0.35, 2000_00, 6 * HOUR, 0.10);
        long buy = 100; // $1

        var first = pricing.quote(buy, 1, Fatigue.NONE, 0);
        assertEquals(35, first.cents());                                        // 35% of buy with no fatigue

        var bulk = pricing.quote(buy, 20_000, Fatigue.NONE, 0);
        assertTrue(bulk.cents() < 20_000 * 35 / 2, "bulk selling one item pays much less");
        assertEquals(1 / 4.5, pricing.multiplier(bulk.after(), 0), 1e-9);      // $7,000 sold against a $2,000 scale
        assertEquals(0.10, pricing.multiplier(pricing.quote(buy, 100_000, Fatigue.NONE, 0).after(), 0), 1e-9); // floor

        double later = pricing.multiplier(bulk.after(), 48 * HOUR);
        assertTrue(later > 0.9, "fatigue fades after 8 half-lives, was " + later);
    }

    static List<List<String>> nine(String m) { return java.util.Collections.nCopies(9, List.of(m)); }
    static List<List<String>> four(String m) { return java.util.Collections.nCopies(4, List.of(m)); }
}
