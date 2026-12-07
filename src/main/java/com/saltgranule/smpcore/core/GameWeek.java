package com.saltgranule.smpcore.core;

import org.bukkit.Bukkit;

/** Weeks of 7 Minecraft days on the main world's clock, for weekly deals and quests. */
public final class GameWeek {

    private static final long TICKS = 7 * 24_000L;

    private GameWeek() { }

    public static long current() {
        return Bukkit.getWorlds().getFirst().getFullTime() / TICKS;
    }

    /** Minecraft days until the next week. */
    public static long daysLeft() {
        long into = Bukkit.getWorlds().getFirst().getFullTime() % TICKS;
        return (TICKS - into + 23_999) / 24_000;
    }
}
