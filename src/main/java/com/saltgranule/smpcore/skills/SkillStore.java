package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Database;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Skill XP per player per skill (skill = name string, so this stays Bukkit-free and testable).
 * XP changes on nearly every block broken, so it's kept in memory and written in batches by flush().
 */
public final class SkillStore {

    private final Map<UUID, Map<String, Long>> xp = new HashMap<>();
    private final Map<UUID, Map<String, long[]>> minuteGain = new HashMap<>(); // {minute, gained in that minute}
    private final Set<UUID> dirty = new HashSet<>();
    private final Database db;
    private final long maxPerMinute;

    // shortcut: all players' skills are loaded at startup like balances; fine for thousands of players.
    public SkillStore(Database db, long maxPerMinute) throws SQLException {
        this.db = db;
        this.maxPerMinute = maxPerMinute;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS skills (
                        player TEXT NOT NULL,
                        skill  TEXT NOT NULL,
                        xp     INTEGER NOT NULL,
                        PRIMARY KEY (player, skill))""");
                // mcMMO-style names: Brawler became Unarmed, Farming Herbalism, and Combat split into Swords and Axes,
                // each keeping all of Combat's XP so nobody loses levels on the weapon they used. Finds nothing after the first run.
                st.execute("UPDATE OR IGNORE skills SET skill = 'unarmed' WHERE skill = 'brawler'");
                st.execute("UPDATE OR IGNORE skills SET skill = 'herbalism' WHERE skill = 'farming'");
                st.execute("INSERT OR IGNORE INTO skills SELECT player, 'swords', xp FROM skills WHERE skill = 'combat'");
                st.execute("INSERT OR IGNORE INTO skills SELECT player, 'axes', xp FROM skills WHERE skill = 'combat'");
                st.execute("DELETE FROM skills WHERE skill IN ('brawler', 'farming', 'combat')");
                try (var rs = st.executeQuery("SELECT player, skill, xp FROM skills")) {
                    while (rs.next()) xp.computeIfAbsent(UUID.fromString(rs.getString(1)), k -> new HashMap<>()).put(rs.getString(2), rs.getLong(3));
                }
            }
        });
    }

    /** Everyone with any skill XP. */
    public java.util.Set<UUID> players() {
        return xp.keySet();
    }

    public long xp(UUID player, String skill) {
        return xp.getOrDefault(player, Map.of()).getOrDefault(skill, 0L);
    }

    /** Adds XP, but never more than maxPerMinute per skill per minute. Returns the XP actually added. */
    public long add(UUID player, String skill, long amount, long now) {
        return add(player, skill, amount, now, 1);
    }

    /** As above, with the cap scaled by {@code capScale}, so an XP event's boost isn't swallowed by the cap. */
    public long add(UUID player, String skill, long amount, long now, double capScale) {
        if (amount <= 0) return 0;
        long minute = now / 60_000;
        long[] gain = minuteGain.computeIfAbsent(player, k -> new HashMap<>()).computeIfAbsent(skill, k -> new long[]{minute, 0});
        if (gain[0] != minute) {
            gain[0] = minute;
            gain[1] = 0;
        }
        long added = Math.min(amount, Math.round(maxPerMinute * capScale) - gain[1]);
        if (added <= 0) return 0;
        gain[1] += added;
        xp.computeIfAbsent(player, k -> new HashMap<>()).merge(skill, added, Long::sum);
        dirty.add(player);
        return added;
    }

    /** Sets a skill's XP outright (admin fixes), ignoring the per-minute cap. */
    public void set(UUID player, String skill, long amount) {
        xp.computeIfAbsent(player, k -> new HashMap<>()).put(skill, Math.max(0, amount));
        dirty.add(player);
    }

    /** Queues a write of every player whose XP changed since the last flush. */
    public void flush() {
        if (dirty.isEmpty()) return;
        Map<UUID, Map<String, Long>> snapshot = new HashMap<>();
        for (UUID id : dirty) snapshot.put(id, Map.copyOf(xp.get(id)));
        dirty.clear();
        db.write(conn -> {
            try (var ps = conn.prepareStatement("""
                    INSERT INTO skills (player, skill, xp) VALUES (?, ?, ?)
                    ON CONFLICT(player, skill) DO UPDATE SET xp = excluded.xp""")) {
                for (var player : snapshot.entrySet()) {
                    for (var skill : player.getValue().entrySet()) {
                        ps.setString(1, player.getKey().toString());
                        ps.setString(2, skill.getKey());
                        ps.setLong(3, skill.getValue());
                        ps.executeUpdate();
                    }
                }
            }
        });
    }
}
