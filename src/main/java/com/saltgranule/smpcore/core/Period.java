package com.saltgranule.smpcore.core;

import java.time.Instant;
import java.time.ZoneId;

/**
 * Real-time reset periods (weekly deals, quests) on the server's clock, the same for everyone whether
 * the server was up or players slept: 24 h periods start at local midnight, 168 h periods on Monday.
 */
public record Period(long millis) {

    private static final long DAY = 86_400_000L;
    private static final long MONDAY_SHIFT = 3 * DAY; // 1970-01-01 was a Thursday

    public static Period hours(double hours) {
        return new Period(Math.max(60_000L, (long) (hours * 3_600_000)));
    }

    /** Which period it is; changes exactly when the period resets. */
    public long current() {
        return current(System.currentTimeMillis());
    }

    public long current(long now) {
        return local(now) / millis;
    }

    /** Time until the next reset, like "2d 4h", "3h 12m" or "45m". */
    public String timeLeft() {
        long minutes = (millis - local(System.currentTimeMillis()) % millis + 59_999) / 60_000;
        if (minutes >= 1440) return minutes / 1440 + "d " + minutes % 1440 / 60 + "h";
        return minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : minutes + "m";
    }

    private static long local(long now) {
        return now + ZoneId.systemDefault().getRules().getOffset(Instant.ofEpochMilli(now)).getTotalSeconds() * 1000L + MONDAY_SHIFT;
    }
}
