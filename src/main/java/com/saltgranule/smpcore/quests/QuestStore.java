package com.saltgranule.smpcore.quests;

import com.saltgranule.smpcore.core.Database;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * This week's quest progress: at most one active quest per player, and each quest can be finished once a week.
 * Progress changes on nearly every block or kill, so it's kept in memory and written in batches by flush();
 * starting, abandoning and finishing are written straight away. No Bukkit here, so it's testable.
 */
public final class QuestStore {

    private final Database db;
    private long week;
    private final Map<UUID, String> active = new HashMap<>();
    private final Map<UUID, Long> progress = new HashMap<>();
    private final Map<UUID, Set<String>> done = new HashMap<>();
    private final Set<UUID> dirty = new HashSet<>();

    public QuestStore(Database db, long week) throws SQLException {
        this.db = db;
        this.week = week;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS quest_progress (owner TEXT NOT NULL, week INTEGER NOT NULL, quest TEXT NOT NULL,"
                        + " progress INTEGER NOT NULL, done INTEGER NOT NULL, PRIMARY KEY (owner, week, quest))");
            }
            try (var ps = conn.prepareStatement("SELECT owner, quest, progress, done FROM quest_progress WHERE week = ?")) {
                ps.setLong(1, week);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        UUID owner = UUID.fromString(rs.getString(1));
                        if (rs.getBoolean(4)) {
                            done.computeIfAbsent(owner, k -> new HashSet<>()).add(rs.getString(2));
                        } else {
                            active.put(owner, rs.getString(2));
                            progress.put(owner, rs.getLong(3));
                        }
                    }
                }
            }
        });
    }

    /** Moves to a new week, dropping everyone's quests. Returns true if the week changed. */
    public synchronized boolean roll(long week) {
        if (week == this.week) return false;
        flush();
        this.week = week;
        active.clear();
        progress.clear();
        done.clear();
        return true;
    }

    public synchronized String active(UUID owner) {
        return active.get(owner);
    }

    public synchronized long progress(UUID owner) {
        return progress.getOrDefault(owner, 0L);
    }

    public synchronized boolean done(UUID owner, String quest) {
        return done.getOrDefault(owner, Set.of()).contains(quest);
    }

    /** Fails if the player already has a quest or finished this one this week. */
    public synchronized boolean start(UUID owner, String quest) {
        if (active.containsKey(owner) || done(owner, quest)) return false;
        active.put(owner, quest);
        progress.put(owner, 0L);
        save(owner, quest, 0, false);
        return true;
    }

    /** Drops the active quest and its progress. Returns the quest, or null if there was none. */
    public synchronized String abandon(UUID owner) {
        String quest = active.remove(owner);
        progress.remove(owner);
        dirty.remove(owner);
        if (quest != null) {
            long w = week;
            db.write(conn -> {
                try (var ps = conn.prepareStatement("DELETE FROM quest_progress WHERE owner = ? AND week = ? AND quest = ?")) {
                    ps.setString(1, owner.toString());
                    ps.setLong(2, w);
                    ps.setString(3, quest);
                    ps.executeUpdate();
                }
            });
        }
        return quest;
    }

    /** Forgets this period's quests for the player, active and finished, so they can do any of them again. */
    public synchronized void reset(UUID owner) {
        active.remove(owner);
        progress.remove(owner);
        dirty.remove(owner);
        done.remove(owner);
        long w = week;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM quest_progress WHERE owner = ? AND week = ?")) {
                ps.setString(1, owner.toString());
                ps.setLong(2, w);
                ps.executeUpdate();
            }
        });
    }

    /**
     * Adds progress to the active quest if it is {@code quest}. Returns true exactly once: when this call finishes it,
     * so the caller hands out the reward once.
     */
    public synchronized boolean add(UUID owner, String quest, long amount, long goal) {
        if (amount <= 0 || !quest.equals(active.get(owner))) return false;
        long now = Math.min(goal, progress.getOrDefault(owner, 0L) + amount);
        if (now < goal) {
            progress.put(owner, now);
            dirty.add(owner);
            return false;
        }
        active.remove(owner);
        progress.remove(owner);
        dirty.remove(owner);
        done.computeIfAbsent(owner, k -> new HashSet<>()).add(quest);
        save(owner, quest, goal, true);
        return true;
    }

    /** Queues a write of every progress change since the last flush. */
    public synchronized void flush() {
        for (UUID owner : dirty) save(owner, active.get(owner), progress.get(owner), false);
        dirty.clear();
    }

    private void save(UUID owner, String quest, long value, boolean finished) {
        long w = week;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO quest_progress VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, owner.toString());
                ps.setLong(2, w);
                ps.setString(3, quest);
                ps.setLong(4, value);
                ps.setBoolean(5, finished);
                ps.executeUpdate();
            }
        });
    }
}
