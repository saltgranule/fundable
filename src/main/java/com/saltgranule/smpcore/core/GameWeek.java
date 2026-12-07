package com.saltgranule.smpcore.core;

import org.bukkit.Bukkit;

/** Weeks of 7 Minecraft days on the main world's clock, for weekly deals and quests. */
public final class GameWeek {

    private static final long TICKS = 7 * 24_000L;

    private GameWeek() { }

    public static long current() {
        return Bukkit.getWorlds().getFirst().getFullTime() / TICKS;
    }

    /** Server time until the next week, like "1h 12m" (sooner if players sleep through nights). */
    public static String timeLeft() {
        long minutes = (TICKS - Bukkit.getWorlds().getFirst().getFullTime() % TICKS + 1199) / 1200;
        return minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : minutes + "m";
    }

    /** Minecraft days until the next week. */
    public static long daysLeft() {
        long into = Bukkit.getWorlds().getFirst().getFullTime() % TICKS;
        return (TICKS - into + 23_999) / 24_000;
    }
}
