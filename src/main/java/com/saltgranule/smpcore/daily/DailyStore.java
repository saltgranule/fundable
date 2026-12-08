package com.saltgranule.smpcore.daily;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Daily rewards: one claim per day. Claiming on consecutive days builds a streak, and the reward is
 * base × √streak, so it keeps growing but each extra day adds a little less. Missing a day starts over at 1.
 */
public final class DailyStore {

    private record State(long lastDay, int streak) { }

    private final Database db;
    private final EconomyService economy;
    private final long base;
    private final Map<UUID, State> states = new HashMap<>();

    public DailyStore(Database db, EconomyService economy, long base) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.base = base;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS daily_rewards (owner TEXT PRIMARY KEY, last_day INTEGER NOT NULL, streak INTEGER NOT NULL)");
                try (var rs = st.executeQuery("SELECT owner, last_day, streak FROM daily_rewards")) {
                    while (rs.next()) states.put(UUID.fromString(rs.getString(1)), new State(rs.getLong(2), rs.getInt(3)));
                }
            }
        });
    }

    /** The reward for a given streak day, in cents. */
    public long reward(int streak) {
        return Math.round(base * Math.sqrt(streak));
    }

    public synchronized boolean claimed(UUID owner, long day) {
        State s = states.get(owner);
        return s != null && s.lastDay() == day;
    }

    /** The streak day the next claim counts as: today's if already claimed, otherwise the streak continues or restarts at 1. */
    public synchronized int nextStreak(UUID owner, long day) {
        State s = states.get(owner);
        if (s == null) return 1;
        if (s.lastDay() == day) return s.streak();
        return s.lastDay() == day - 1 ? s.streak() + 1 : 1;
    }

    /** Claims today's reward. Returns the amount paid in cents, or 0 if it was already claimed today. */
    public synchronized long claim(UUID owner, long day) {
        if (claimed(owner, day)) return 0;
        int streak = nextStreak(owner, day);
        long reward = reward(streak);
        if (!economy.deposit(owner, reward, "daily reward, day " + streak)) return 0;
        states.put(owner, new State(day, streak));
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO daily_rewards VALUES (?, ?, ?)")) {
                ps.setString(1, owner.toString());
                ps.setLong(2, day);
                ps.setInt(3, streak);
                ps.executeUpdate();
            }
        });
        return reward;
    }
}
