package com.saltgranule.smpcore.skills;

import java.util.ArrayList;
import java.util.List;

/**
 * XP needed to go from level L-1 to L is ceil(base × L^exponent). Levels never stop; bonuses
 * stop growing at bonusLevel so percentages can't pass their configured maximum.
 */
public final class SkillCurve {

    /** Far beyond reach (~25 trillion XP at the default curve); only stops corrupt or absurd XP values from looping for ages. */
    private static final int LEVEL_LIMIT = 100_000;

    private final double base;
    private final double exponent;
    private final int bonusLevel;
    private final List<Long> totalToReach = new ArrayList<>(List.of(0L)); // totalToReach[L] = XP to reach level L, grown on demand

    public SkillCurve(double base, double exponent, int bonusLevel) {
        this.base = base;
        this.exponent = exponent;
        this.bonusLevel = Math.max(1, bonusLevel);
    }

    /** Level at which bonuses reach full strength. */
    public int bonusLevel() {
        return bonusLevel;
    }

    public int level(long xp) {
        int level = 0;
        while (level < LEVEL_LIMIT && xp >= start(level + 1)) level++;
        return level;
    }

    /** XP at which this level starts (saturates instead of overflowing). */
    public synchronized long start(int level) {
        while (totalToReach.size() <= level) {
            int next = totalToReach.size();
            long step = (long) Math.ceil(base * Math.pow(next, exponent));
            long prev = totalToReach.get(next - 1);
            totalToReach.add(prev > Long.MAX_VALUE - step ? Long.MAX_VALUE : prev + step);
        }
        return totalToReach.get(level);
    }

    /** XP at which the next level starts. */
    public long next(int level) {
        return start(level + 1);
    }

    /** 0.0 at level 0, 1.0 from bonusLevel on: every skill bonus scales with this. */
    public double progress(int level) {
        return Math.min(1.0, (double) level / bonusLevel);
    }

    /** Adds {@code add} to the meter at {@code key} and takes out every whole 1: the number of bonuses that pay out now. */
    static int payout(java.util.Map<String, Double> meter, String key, double add) {
        if (add <= 0) return 0;
        double total = meter.merge(key, add, Double::sum);
        int whole = (int) total;
        if (whole > 0) meter.put(key, total - whole);
        return whole;
    }
}
