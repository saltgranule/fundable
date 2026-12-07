package com.saltgranule.smpcore.shop;

/**
 * Sell price = buy price × ratio × a fatigue multiplier. Fatigue grows with the value a player has sold
 * of one item and halves every half-life, so only spamming one item is punished.
 *
 * @param ratio       sell price as a share of buy price, e.g. 0.35
 * @param scaleCents  sold value at which the price is halved
 * @param halfLifeMs  how fast fatigue fades
 * @param floor       lowest multiplier, e.g. 0.10
 */
public record SellPricing(double ratio, double scaleCents, double halfLifeMs, double floor) {

    public record Fatigue(double value, long time) {
        public static final Fatigue NONE = new Fatigue(0, 0);
    }

    public record Quote(long cents, Fatigue after) { }

    public double multiplier(Fatigue fatigue, long now) {
        return multiplier(decayed(fatigue, now));
    }

    /** What selling {@code amount} units pays; each unit is priced at the fatigue left after the previous ones. */
    public Quote quote(long buyCents, int amount, Fatigue fatigue, long now) {
        double current = decayed(fatigue, now);
        double unit = buyCents * ratio;
        double total = 0;
        for (int i = 0; i < amount; i++) {
            total += unit * multiplier(current);
            current += unit;
        }
        return new Quote((long) Math.floor(total), new Fatigue(current, now));
    }

    private double multiplier(double fatigue) {
        return Math.max(floor, 1 / (1 + fatigue / scaleCents));
    }

    private double decayed(Fatigue f, long now) {
        return f.value() * Math.pow(0.5, Math.max(0, now - f.time()) / halfLifeMs);
    }
}
