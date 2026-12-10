package com.saltgranule.smpcore.events;

import com.saltgranule.smpcore.core.Database;

import java.sql.SQLException;
import java.util.Locale;

/**
 * The server-wide event an admin is running (Christmas, a weekend boost...): a name, a sell price multiplier
 * and a skill XP multiplier. One at a time; it lasts until an admin stops it and survives restarts. No Bukkit here.
 */
public final class ServerEvent {

    public record Event(String name, double money, double xp) { }

    private final Database db;
    private volatile Event current; // read by sells and skill XP on the main thread, set by the command

    public ServerEvent(Database db) throws SQLException {
        this.db = db;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS server_event (id INTEGER PRIMARY KEY CHECK (id = 1), name TEXT NOT NULL,"
                        + " money REAL NOT NULL, xp REAL NOT NULL)");
                try (var rs = st.executeQuery("SELECT name, money, xp FROM server_event")) {
                    if (rs.next()) current = new Event(rs.getString(1), rs.getDouble(2), rs.getDouble(3));
                }
            }
        });
    }

    /** The running event, or null. */
    public Event current() {
        return current;
    }

    public double money() {
        Event e = current;
        return e == null ? 1 : e.money();
    }

    public double xp() {
        Event e = current;
        return e == null ? 1 : e.xp();
    }

    public void start(String name, double money, double xp) {
        if (!(money > 0 && xp > 0)) throw new IllegalArgumentException("multipliers must be above 0");
        current = new Event(name, money, xp);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO server_event VALUES (1, ?, ?, ?)")) {
                ps.setString(1, name);
                ps.setDouble(2, money);
                ps.setDouble(3, xp);
                ps.executeUpdate();
            }
        });
    }

    /** Ends the event; returns the one that was running, or null. */
    public Event stop() {
        Event was = current;
        current = null;
        db.write(conn -> conn.createStatement().execute("DELETE FROM server_event"));
        return was;
    }

    /** "Christmas: 2x sell prices, 1.5x skill XP" (leaving out multipliers of 1), or "" with no event. */
    public String describe() {
        Event e = current;
        if (e == null) return "";
        String boosts = (e.money() != 1 ? times(e.money()) + " sell prices" : "")
                + (e.money() != 1 && e.xp() != 1 ? ", " : "")
                + (e.xp() != 1 ? times(e.xp()) + " skill XP" : "");
        return boosts.isEmpty() ? e.name() : e.name() + ": " + boosts;
    }

    static String times(double m) {
        return (m == Math.rint(m) ? String.valueOf((long) m) : String.format(Locale.US, "%s", m)) + "x";
    }
}
