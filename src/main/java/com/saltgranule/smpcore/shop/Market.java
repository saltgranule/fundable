package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.shop.MarketPricing.State;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Market multipliers and hourly sales totals, kept in memory and saved on every sale, so a restart
 * neither resets prices nor the "most sold" list. Items are material names. No Bukkit here, so it's testable.
 */
public final class Market {

    private static final long HOUR = 3_600_000;

    private final Database db;
    private final MarketPricing pricing;
    private final long statsHours;
    private final Map<String, State> states = new HashMap<>();
    private final Map<Long, Map<String, Long>> sales = new HashMap<>(); // hour → item → cents paid out

    public Market(Database db, MarketPricing pricing, long statsHours, long now) throws SQLException {
        this.db = db;
        this.pricing = pricing;
        this.statsHours = statsHours;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS market_prices (item TEXT PRIMARY KEY, multiplier REAL NOT NULL, time INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS market_sales (hour INTEGER NOT NULL, item TEXT NOT NULL, cents INTEGER NOT NULL, PRIMARY KEY (hour, item))");
                try (var rs = st.executeQuery("SELECT item, multiplier, time FROM market_prices")) {
                    while (rs.next()) states.put(rs.getString(1), new State(rs.getDouble(2), rs.getLong(3)));
                }
            }
            try (var ps = conn.prepareStatement("SELECT hour, item, cents FROM market_sales WHERE hour > ?")) {
                ps.setLong(1, now / HOUR - statsHours);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) sales.computeIfAbsent(rs.getLong(1), k -> new HashMap<>()).put(rs.getString(2), rs.getLong(3));
                }
            }
        });
    }

    public synchronized double multiplier(String item, long now) {
        return pricing.multiplier(item, states.get(item), now);
    }

    /** What selling would pay, without selling. */
    public synchronized long quote(String item, long buyCents, int amount, long now) {
        return pricing.quote(item, buyCents, amount, states.get(item), now).cents();
    }

    /** Sells: returns what it pays, lowers the price and records the sale. The caller pays the player. */
    public synchronized long sell(String item, long buyCents, int amount, long now) {
        var quote = pricing.quote(item, buyCents, amount, states.get(item), now);
        states.put(item, quote.after());
        long hour = now / HOUR;
        sales.computeIfAbsent(hour, k -> new HashMap<>()).merge(item, quote.cents(), Long::sum);
        sales.keySet().removeIf(h -> h <= hour - statsHours);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO market_prices VALUES (?, ?, ?)")) {
                ps.setString(1, item);
                ps.setDouble(2, quote.after().multiplier());
                ps.setLong(3, now);
                ps.executeUpdate();
            }
            try (var ps = conn.prepareStatement("INSERT INTO market_sales VALUES (?, ?, ?) ON CONFLICT (hour, item) DO UPDATE SET cents = cents + excluded.cents")) {
                ps.setLong(1, hour);
                ps.setString(2, item);
                ps.setLong(3, quote.cents());
                ps.executeUpdate();
            }
            try (var ps = conn.prepareStatement("DELETE FROM market_sales WHERE hour <= ?")) {
                ps.setLong(1, hour - statsHours);
                ps.executeUpdate();
            }
        });
        return quote.cents();
    }

    /** The {@code count} items that paid out the most over the stats window, most first. */
    public synchronized List<Map.Entry<String, Long>> topSold(long now, int count) {
        Map<String, Long> totals = new HashMap<>();
        long oldest = now / HOUR - statsHours;
        sales.forEach((hour, items) -> {
            if (hour > oldest) items.forEach((item, cents) -> totals.merge(item, cents, Long::sum));
        });
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(totals.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        return sorted.subList(0, Math.min(count, sorted.size()));
    }
}
