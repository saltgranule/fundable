package com.saltgranule.smpcore.homes;

import com.saltgranule.smpcore.core.Database;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Saved homes, all kept in memory and written through to the database (no Bukkit, so it's testable). */
public final class HomeStore {

    public record Home(String name, String world, double x, double y, double z, float yaw, float pitch) { }

    public enum SetResult { CREATED, MOVED, LIMIT }

    private final Database db;
    private final Map<UUID, Map<String, Home>> homes = new HashMap<>();

    public HomeStore(Database db) throws SQLException {
        this.db = db;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS homes (
                        player TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL,
                        x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL,
                        PRIMARY KEY (player, name))""");
                try (var rs = st.executeQuery("SELECT player, name, world, x, y, z, yaw, pitch FROM homes")) {
                    while (rs.next()) {
                        var home = new Home(rs.getString(2), rs.getString(3), rs.getDouble(4), rs.getDouble(5), rs.getDouble(6), rs.getFloat(7), rs.getFloat(8));
                        mine(UUID.fromString(rs.getString(1))).put(key(home.name()), home);
                    }
                }
            }
        });
    }

    public synchronized List<Home> homes(UUID player) {
        return List.copyOf(mine(player).values());
    }

    public synchronized Home get(UUID player, String name) {
        return mine(player).get(key(name));
    }

    /** Saves a home; an existing name is moved, a new one only if the player is under {@code max}. */
    public synchronized SetResult set(UUID player, Home home, int max) {
        home = new Home(key(home.name()), home.world(), home.x(), home.y(), home.z(), home.yaw(), home.pitch()); // names are case-insensitive
        var mine = mine(player);
        boolean exists = mine.containsKey(home.name());
        if (!exists && mine.size() >= max) return SetResult.LIMIT;
        Home saved = home;
        mine.put(saved.name(), saved);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO homes VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, saved.name());
                ps.setString(3, saved.world());
                ps.setDouble(4, saved.x());
                ps.setDouble(5, saved.y());
                ps.setDouble(6, saved.z());
                ps.setFloat(7, saved.yaw());
                ps.setFloat(8, saved.pitch());
                ps.executeUpdate();
            }
        });
        return exists ? SetResult.MOVED : SetResult.CREATED;
    }

    public synchronized boolean delete(UUID player, String name) {
        if (mine(player).remove(key(name)) == null) return false;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM homes WHERE player = ? AND name = ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, key(name));
                ps.executeUpdate();
            }
        });
        return true;
    }

    private Map<String, Home> mine(UUID player) {
        return homes.computeIfAbsent(player, k -> new TreeMap<>());
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
