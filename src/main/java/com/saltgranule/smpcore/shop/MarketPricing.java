package com.saltgranule.smpcore.shop;

import java.util.Set;
import java.util.SplittableRandom;

/**
 * Server-wide sell prices: sell price = buy price × ratio × the item's market multiplier.
 * Selling lowers the multiplier for everyone (down to {@code min}); it then recovers toward a target that
 * drifts randomly within ±{@code drift} every drift period for farmable items, so their prices move even when nobody
 * sells; other items settle back to normal.
 * Buy prices never move, and the highest sell price (ratio × (1 + drift)) stays below them, so buying to resell never pays.
 *
 * @param ratio         sell price as a share of buy price at a multiplier of 1, e.g. 0.35
 * @param impactCents   sell value that lowers the multiplier by 1.0 (so a tenth of it lowers it by 10%)
 * @param halfLifeMs    how fast a price recovers toward its target
 * @param min           lowest multiplier, e.g. 0.5
 * @param drift         how far targets wander from 1, e.g. 0.25
 * @param driftPeriodMs how often targets change
 * @param drifting      items whose targets drift (the farmable ones); a random price on a slab or a bed is just noise
 */
public record MarketPricing(double ratio, double impactCents, double halfLifeMs, double min, double drift, long driftPeriodMs, Set<String> drifting) {

    /** An item's multiplier when it was last sold. */
    public record State(double multiplier, long time) { }

    public record Quote(long cents, State after) { }

    /** Where an item's multiplier settles when nobody sells it; the same on every restart. */
    public double target(String item, long now) {
        if (!drifting.contains(item)) return 1;
        long period = now / driftPeriodMs;
        double r = new SplittableRandom(item.hashCode() * 0x9E3779B97F4A7C15L + period).nextDouble();
        return 1 + (r * 2 - 1) * drift;
    }

    /** The multiplier now; null state means never sold. */
    public double multiplier(String item, State state, long now) {
        double target = target(item, now);
        if (state == null) return target;
        return target + (state.multiplier() - target) * Math.pow(0.5, Math.max(0, now - state.time()) / halfLifeMs);
    }

    /** What selling {@code amount} units pays; each unit is priced after the drop the previous ones caused. */
    public Quote quote(String item, long buyCents, int amount, State state, long now) {
        double m = multiplier(item, state, now);
        double total = 0;
        for (int i = 0; i < amount; i++) {
            double paid = buyCents * ratio * m;
            total += paid;
            m = Math.max(min, m - paid / impactCents);
        }
        return new Quote((long) Math.floor(total), new State(m, now));
    }
}
