package com.saltgranule.smpcore.warps;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Public warps (no Bukkit, so it's testable). Creating one costs a fee and takes a normal spot;
 * owners can also buy one of a few featured spots for a while. Money is taken before anything is saved.
 */
public final class WarpStore {

    public record Warp(String name, UUID owner, String ownerName, String icon, String world,
                       double x, double y, double z, float yaw, float pitch, long created, long featuredUntil, int visits) {
        public boolean featured(long now) { return featuredUntil > now; }
    }

    public record Settings(long createFee, int maxPerPlayer, int featuredSlots, long featuredPrice, long featuredMs) { }

    public enum Result { OK, TAKEN, LIMIT, NOT_FOUND, FULL, NO_MONEY }

    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final Map<String, Warp> warps = new LinkedHashMap<>(); // lowercase name -> warp

    public WarpStore(Database db, EconomyService economy, Settings settings) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS warps (
                        key TEXT PRIMARY KEY, name TEXT NOT NULL, owner TEXT NOT NULL, owner_name TEXT NOT NULL,
                        icon TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL,
                        yaw REAL NOT NULL, pitch REAL NOT NULL, created INTEGER NOT NULL,
                        featured_until INTEGER NOT NULL, visits INTEGER NOT NULL)""");
                try (var rs = st.executeQuery("SELECT name, owner, owner_name, icon, world, x, y, z, yaw, pitch, created, featured_until, visits FROM warps")) {
                    while (rs.next()) {
                        var w = new Warp(rs.getString(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getString(5),
                                rs.getDouble(6), rs.getDouble(7), rs.getDouble(8), rs.getFloat(9), rs.getFloat(10), rs.getLong(11), rs.getLong(12), rs.getInt(13));
                        warps.put(key(w.name()), w);
                    }
                }
            }
        });
    }

    public Settings settings() {
        return settings;
    }

    public synchronized Warp get(String name) {
        return warps.get(key(name));
    }

    /** Featured warps first (longest-running first), then the rest by visits. */
    public synchronized List<Warp> list(long now) {
        return warps.values().stream()
                .sorted(Comparator.comparing((Warp w) -> !w.featured(now)).thenComparing(Comparator.comparingInt(Warp::visits).reversed()))
                .toList();
    }

    public synchronized List<Warp> owned(UUID owner) {
        return warps.values().stream().filter(w -> w.owner().equals(owner)).toList();
    }

    /** Pays the fee and saves the warp. Nothing is charged if the name is taken or the player is at their limit. */
    public synchronized Result create(Warp warp) {
        if (warps.containsKey(key(warp.name()))) return Result.TAKEN;
        if (owned(warp.owner()).size() >= settings.maxPerPlayer()) return Result.LIMIT;
        if (settings.createFee() > 0 && !economy.withdraw(warp.owner(), settings.createFee(), "/pwarp create " + warp.name())) return Result.NO_MONEY;
        save(warp);
        return Result.OK;
    }

    /** Owners (or admins) delete; the fee isn't refunded. */
    public synchronized Result delete(String name, UUID by, boolean admin) {
        Warp w = get(name);
        if (w == null || (!admin && !w.owner().equals(by))) return Result.NOT_FOUND;
        warps.remove(key(name));
        db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM warps WHERE key = ?")) {
                ps.setString(1, key(name));
                ps.executeUpdate();
            }
        });
        return Result.OK;
    }

    /** Buys (or extends) a featured spot. Only {@code featuredSlots} warps can be featured at once. */
    public synchronized Result feature(String name, UUID by, long now) {
        Warp w = get(name);
        if (w == null || !w.owner().equals(by)) return Result.NOT_FOUND;
        long taken = warps.values().stream().filter(o -> o.featured(now) && o != w).count();
        if (!w.featured(now) && taken >= settings.featuredSlots()) return Result.FULL;
        if (settings.featuredPrice() > 0 && !economy.withdraw(by, settings.featuredPrice(), "/pwarp feature " + w.name())) return Result.NO_MONEY;
        save(with(w, Math.max(now, w.featuredUntil()) + settings.featuredMs(), w.visits()));
        return Result.OK;
    }

    /** Counts a visit from someone other than the owner. */
    public synchronized void visit(String name, UUID by) {
        Warp w = get(name);
        if (w != null && !w.owner().equals(by)) save(with(w, w.featuredUntil(), w.visits() + 1));
    }

    /** Free featured spots right now. */
    public synchronized int freeFeatured(long now) {
        return (int) Math.max(0, settings.featuredSlots() - warps.values().stream().filter(w -> w.featured(now)).count());
    }

    private void save(Warp w) {
        warps.put(key(w.name()), w);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO warps VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, key(w.name()));
                ps.setString(2, w.name());
                ps.setString(3, w.owner().toString());
                ps.setString(4, w.ownerName());
                ps.setString(5, w.icon());
                ps.setString(6, w.world());
                ps.setDouble(7, w.x());
                ps.setDouble(8, w.y());
                ps.setDouble(9, w.z());
                ps.setFloat(10, w.yaw());
                ps.setFloat(11, w.pitch());
                ps.setLong(12, w.created());
                ps.setLong(13, w.featuredUntil());
                ps.setInt(14, w.visits());
                ps.executeUpdate();
            }
        });
    }

    private static Warp with(Warp w, long featuredUntil, int visits) {
        return new Warp(w.name(), w.owner(), w.ownerName(), w.icon(), w.world(), w.x(), w.y(), w.z(), w.yaw(), w.pitch(), w.created(), featuredUntil, visits);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
