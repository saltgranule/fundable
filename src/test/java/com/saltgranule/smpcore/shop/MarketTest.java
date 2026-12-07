package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class MarketTest {

    static final long HOUR = 3_600_000;
    static final MarketPricing PRICING = new MarketPricing(0.35, 5000_00, 6 * HOUR, 0.5, 0.25, 6 * HOUR, java.util.Set.of("CARROT", "POTATO"));

    @TempDir Path dir;

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("market.db"), Logger.getLogger("test"));
    }

    @Test
    void targetsDriftWithinRangeAndNeverReachTheBuyPrice() {
        boolean moved = false;
        for (long t = 0; t < 100 * HOUR; t += 6 * HOUR) {
            double target = PRICING.target("CARROT", t);
            assertTrue(target >= 0.75 && target <= 1.25, "target in range: " + target);
            assertEquals(target, PRICING.target("CARROT", t + HOUR), "same within a period, so restarts don't change it");
            moved |= target != PRICING.target("CARROT", 0);
            // weekly deals add up to +47%: still below buying it back
            assertTrue(PRICING.quote("CARROT", 100_00, 1, null, t).cents() * 1.47 < 100_00);
        }
        assertTrue(moved, "prices move over time");
        assertEquals(1, PRICING.target("OAK_SLAB", 0), "non-farmable items don't drift");
    }

    @Test
    void sellingLowersThePriceForEveryoneThenItRecovers() {
        long now = 1000 * HOUR;
        double start = PRICING.multiplier("CARROT", null, now);
        var small = PRICING.quote("CARROT", 100, 64, null, now);
        assertEquals(64 * 35 * start, small.cents(), 64, "a stack barely moves the price");

        var dump = PRICING.quote("CARROT", 100_00, 2_000, null, now); // $70,000 worth at the start price
        assertEquals(0.5, dump.after().multiplier(), 1e-9, "floor");
        assertTrue(dump.cents() < 2_000 * 35_00 * start * 0.75, "a dump pays less and less as it goes");

        double later = PRICING.multiplier("CARROT", dump.after(), now + 48 * HOUR);
        assertEquals(PRICING.target("CARROT", now + 48 * HOUR), later, 0.01, "recovered after 8 half-lives");
    }

    @Test
    void salesAndPricesSurviveRestartsAndOldSalesDropOff() throws Exception {
        long now = 1000 * HOUR;
        Database db = open();
        var market = new Market(db, PRICING, 48, now);
        long paid = market.sell("CARROT", 100_00, 500, now - 50 * HOUR); // outside the 48 h window
        market.sell("CARROT", 100_00, 100, now);
        market.sell("POTATO", 100_00, 300, now);
        double carrot = market.multiplier("CARROT", now);
        assertTrue(paid > 0);
        assertTrue(carrot < PRICING.target("CARROT", now));
        db.close();

        db = open();
        market = new Market(db, PRICING, 48, now);
        assertEquals(carrot, market.multiplier("CARROT", now), 1e-9, "price survives a restart");
        var top = market.topSold(now, 10);
        assertEquals("POTATO", top.get(0).getKey());
        assertEquals("CARROT", top.get(1).getKey());
        assertTrue(top.get(1).getValue() < paid, "only the last 48 h count");
        db.close();
    }
}
