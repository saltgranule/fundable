package com.saltgranule.smpcore.skills;

/** XP needed to go from level L-1 to L is ceil(base × L^exponent). Levels run 0..maxLevel. */
public final class SkillCurve {

    private final long[] totalToReach; // totalToReach[L] = XP needed to reach level L from 0
    private final int maxLevel;

    public SkillCurve(double base, double exponent, int maxLevel) {
        this.maxLevel = maxLevel;
        totalToReach = new long[maxLevel + 1];
        for (int level = 1; level <= maxLevel; level++) {
            totalToReach[level] = totalToReach[level - 1] + (long) Math.ceil(base * Math.pow(level, exponent));
        }
    }

    public int maxLevel() {
        return maxLevel;
    }

    public int level(long xp) {
        int level = 0;
        while (level < maxLevel && xp >= totalToReach[level + 1]) level++;
        return level;
    }

    /** XP at which this level starts. */
    public long start(int level) {
        return totalToReach[Math.min(level, maxLevel)];
    }

    /** XP at which the next level starts, or the max level's start if maxed. */
    public long next(int level) {
        return totalToReach[Math.min(level + 1, maxLevel)];
    }

    /** 0.0 at level 0, 1.0 at max level: every skill bonus scales with this. */
    public double progress(int level) {
        return (double) level / maxLevel;
    }
}
