package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fly time and wand sales. Wands sell like kits (limited copies, one per player, each copy dearer than the last),
 * but every wand is on sale every day and its stock refills at the daily reset. Fly time ticks down every second
 * a player flies, so it's kept in memory and written in batches by {@link #flush()}. No Bukkit here.
 */
public final class TokenStore {

    public enum Result { OK, UNKNOWN, SOLD_OUT, ALREADY_BOUGHT, NO_MONEY }

    public record Wand(String id, long price, int stock, int uses) { }

    public record Purchase(Result result, long price) { }

    private record Sale(String wand, UUID buyer, long day) { }

    private final Database db;
    private final EconomyService economy;
    private final double priceGrowth;
    private final Map<String, Wand> wands = new LinkedHashMap<>();
    private final List<Sale> sales = new ArrayList<>();
    private final Map<String, Integer> extra = new HashMap<>(); // "wand:day" → copies an admin added that day
    private final Map<UUID, Long> fly = new HashMap<>(); // seconds left
    private final Set<UUID> dirty = new HashSet<>();

    public TokenStore(Database db, EconomyService economy, double priceGrowth, List<Wand> wands) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.priceGrowth = priceGrowth;
        for (Wand w : wands) this.wands.put(w.id(), w);
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS fly_time (player TEXT PRIMARY KEY, seconds INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS wand_sales (wand TEXT NOT NULL, buyer TEXT NOT NULL, day INTEGER NOT NULL,"
                        + " price INTEGER NOT NULL, time INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS wand_restock (wand TEXT NOT NULL, day INTEGER NOT NULL, extra INTEGER NOT NULL, PRIMARY KEY (wand, day))");
                try (var rs = st.executeQuery("SELECT player, seconds FROM fly_time")) {
                    while (rs.next()) fly.put(UUID.fromString(rs.getString(1)), rs.getLong(2));
                }
                try (var rs = st.executeQuery("SELECT wand, buyer, day FROM wand_sales")) {
                    while (rs.next()) sales.add(new Sale(rs.getString(1), UUID.fromString(rs.getString(2)), rs.getLong(3)));
                }
                try (var rs = st.executeQuery("SELECT wand, day, extra FROM wand_restock")) {
                    while (rs.next()) extra.put(rs.getString(1) + ":" + rs.getLong(2), rs.getInt(3));
                }
            }
        });
    }

    public List<Wand> wands() {
        return List.copyOf(wands.values());
    }

    public Wand wand(String id) {
        return wands.get(id);
    }

    // ---- wands ----

    private long soldOn(String wand, long day) {
        return sales.stream().filter(s -> s.wand().equals(wand) && s.day() == day).count();
    }

    public synchronized int left(String wand, long day) {
        return (int) Math.max(0, wands.get(wand).stock() + extra.getOrDefault(wand + ":" + day, 0) - soldOn(wand, day));
    }

    public synchronized long price(String wand, long day) {
        return Math.round(wands.get(wand).price() * Math.pow(priceGrowth, soldOn(wand, day)));
    }

    public synchronized boolean bought(UUID buyer, String wand, long day) {
        return sales.stream().anyMatch(s -> s.wand().equals(wand) && s.day() == day && s.buyer().equals(buyer));
    }

    /** Charges the buyer and records the sale. The caller gives the wand only when the result is OK. */
    public synchronized Purchase buy(UUID buyer, String wand, long day, long now) {
        if (!wands.containsKey(wand)) return new Purchase(Result.UNKNOWN, 0);
        if (bought(buyer, wand, day)) return new Purchase(Result.ALREADY_BOUGHT, 0);
        if (left(wand, day) <= 0) return new Purchase(Result.SOLD_OUT, 0);
        long price = price(wand, day);
        if (!economy.withdraw(buyer, price, "wand " + wand)) return new Purchase(Result.NO_MONEY, price);
        sales.add(new Sale(wand, buyer, day));
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT INTO wand_sales VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, wand);
                ps.setString(2, buyer.toString());
                ps.setLong(3, day);
                ps.setLong(4, price);
                ps.setLong(5, now);
                ps.executeUpdate();
            }
        });
        return new Purchase(Result.OK, price);
    }

    /** Adds copies to today's stock only; tomorrow starts from the configured stock again. Returns copies left today. */
    public synchronized int restock(String wand, long day, int amount) {
        String key = wand + ":" + day;
        int added = extra.merge(key, amount, Integer::sum);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO wand_restock VALUES (?, ?, ?)")) {
                ps.setString(1, wand);
                ps.setLong(2, day);
                ps.setInt(3, added);
                ps.executeUpdate();
            }
        });
        return left(wand, day);
    }

    // ---- fly time ----

    public synchronized long flyLeft(UUID player) {
        return fly.getOrDefault(player, 0L);
    }

    /** Sets fly time (never below 0). Returns the new total. */
    public synchronized long setFly(UUID player, long seconds) {
        long s = Math.max(0, seconds);
        fly.put(player, s);
        dirty.add(player);
        return s;
    }

    public synchronized long addFly(UUID player, long seconds) {
        return setFly(player, flyLeft(player) + seconds);
    }

    /** Writes changed fly times on the DB thread. */
    public synchronized void flush() {
        if (dirty.isEmpty()) return;
        Map<UUID, Long> rows = new HashMap<>();
        for (UUID id : dirty) rows.put(id, fly.get(id));
        dirty.clear();
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO fly_time VALUES (?, ?)")) {
                for (var e : rows.entrySet()) {
                    ps.setString(1, e.getKey().toString());
                    ps.setLong(2, e.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }
}
