package com.saltgranule.smpcore.kits;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Kit sales and the daily rotation. Each day a few kits are drawn, weighted by tier, never repeating yesterday's;
 * the draw is saved so a restart keeps the same kits. Rare and Epic stock refills each time a kit is drawn,
 * Legendary stock only through {@link #restock}, and a Legendary is only drawn while it has stock. No Bukkit here.
 */
public final class KitStore {

    public enum Tier { RARE, EPIC, LEGENDARY }

    public enum Result { OK, NOT_TODAY, SOLD_OUT, ALREADY_BOUGHT, NO_MONEY }

    public record Kit(String id, Tier tier, long price) { }

    public record TierSettings(int weight, int stock) { }

    public record Settings(int perDay, double priceGrowth, Map<Tier, TierSettings> tiers) { }

    public record Purchase(Result result, int serial, long price) { }

    private record Sale(String kit, UUID buyer, long day) { }

    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final Random random;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private final List<Sale> sales = new ArrayList<>();
    private final Map<String, Integer> serials = new HashMap<>();
    private final Map<String, Integer> legendaryStock = new HashMap<>();
    private final Map<Long, List<String>> draws = new HashMap<>();

    public KitStore(Database db, EconomyService economy, Settings settings, List<Kit> kits, Random random) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        this.random = random;
        for (Kit k : kits) this.kits.put(k.id(), k);
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS kit_sales (kit TEXT NOT NULL, serial INTEGER NOT NULL, buyer TEXT NOT NULL,"
                        + " day INTEGER NOT NULL, price INTEGER NOT NULL, time INTEGER NOT NULL, PRIMARY KEY (kit, serial))");
                st.execute("CREATE TABLE IF NOT EXISTS kit_stock (kit TEXT PRIMARY KEY, stock INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS kit_days (day INTEGER PRIMARY KEY, kits TEXT NOT NULL)");
                try (var rs = st.executeQuery("SELECT kit, serial, buyer, day FROM kit_sales")) {
                    while (rs.next()) {
                        sales.add(new Sale(rs.getString(1), UUID.fromString(rs.getString(3)), rs.getLong(4)));
                        serials.merge(rs.getString(1), rs.getInt(2), Math::max);
                    }
                }
                try (var rs = st.executeQuery("SELECT kit, stock FROM kit_stock")) {
                    while (rs.next()) legendaryStock.put(rs.getString(1), rs.getInt(2));
                }
                try (var rs = st.executeQuery("SELECT day, kits FROM kit_days")) {
                    while (rs.next()) draws.put(rs.getLong(1), rs.getString(2).isEmpty() ? List.of() : List.of(rs.getString(2).split(",")));
                }
            }
        });
    }

    public Kit kit(String id) {
        return kits.get(id);
    }

    /** Today's kits, drawn and saved the first time the day is asked for. Kits removed from the config are left out. */
    public synchronized List<String> today(long day) {
        // a day saved before some of its kits were removed or renamed in the config is drawn again, so it's never left short
        if (!draws.containsKey(day) || !draws.get(day).stream().allMatch(kits::containsKey)) draw(day);
        return draws.get(day).stream().filter(kits::containsKey).toList();
    }

    /** Draws the day's kits again. */
    public synchronized void reroll(long day) {
        draw(day);
    }

    private void draw(long day) {
        var yesterday = draws.getOrDefault(day - 1, List.of());
        var pool = new ArrayList<Kit>();
        for (Kit k : kits.values()) {
            if (yesterday.contains(k.id()) || weight(k) <= 0) continue;
            if (k.tier() == Tier.LEGENDARY && legendaryStock(k.id()) <= 0) continue;
            pool.add(k);
        }
        var picked = new ArrayList<String>();
        while (picked.size() < settings.perDay() && !pool.isEmpty()) {
            int total = pool.stream().mapToInt(this::weight).sum();
            int roll = random.nextInt(total);
            for (int i = 0; i < pool.size(); i++) {
                roll -= weight(pool.get(i));
                if (roll < 0) {
                    picked.add(pool.remove(i).id());
                    break;
                }
            }
        }
        draws.put(day, List.copyOf(picked));
        String joined = String.join(",", picked);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO kit_days VALUES (?, ?)")) {
                ps.setLong(1, day);
                ps.setString(2, joined);
                ps.executeUpdate();
            }
        });
    }

    private int weight(Kit k) {
        return settings.tiers().get(k.tier()).weight();
    }

    private int legendaryStock(String kit) {
        return legendaryStock.getOrDefault(kit, settings.tiers().get(Tier.LEGENDARY).stock());
    }

    private long soldOn(String kit, long day) {
        return sales.stream().filter(s -> s.kit().equals(kit) && s.day() == day).count();
    }

    /** Copies left: this appearance's for Rare and Epic, the lasting stock for Legendary. */
    public synchronized int left(String kit, long day) {
        Kit k = kits.get(kit);
        if (k.tier() == Tier.LEGENDARY) return legendaryStock(kit);
        return (int) Math.max(0, settings.tiers().get(k.tier()).stock() - soldOn(kit, day));
    }

    /** The next copy's price: each copy sold today costs more than the last. */
    public synchronized long price(String kit, long day) {
        return Math.round(kits.get(kit).price() * Math.pow(settings.priceGrowth(), soldOn(kit, day)));
    }

    public synchronized boolean bought(UUID buyer, String kit, long day) {
        return sales.stream().anyMatch(s -> s.kit().equals(kit) && s.day() == day && s.buyer().equals(buyer));
    }

    /** Why the player can't buy this kit today, or OK. Doesn't check money. */
    public synchronized Result check(UUID buyer, String kit, long day) {
        if (!kits.containsKey(kit) || !today(day).contains(kit)) return Result.NOT_TODAY;
        if (bought(buyer, kit, day)) return Result.ALREADY_BOUGHT;
        if (left(kit, day) <= 0) return Result.SOLD_OUT;
        return Result.OK;
    }

    /** Charges the buyer and records the sale. The caller gives the items only when the result is OK. */
    public synchronized Purchase buy(UUID buyer, String kit, long day, long now) {
        Result r = check(buyer, kit, day);
        if (r != Result.OK) return new Purchase(r, 0, 0);
        long price = price(kit, day);
        int serial = serials.getOrDefault(kit, 0) + 1;
        if (!economy.withdraw(buyer, price, "kit " + kit + " #" + serial)) return new Purchase(Result.NO_MONEY, 0, price);
        serials.put(kit, serial);
        sales.add(new Sale(kit, buyer, day));
        if (kits.get(kit).tier() == Tier.LEGENDARY) setStock(kit, legendaryStock(kit) - 1);
        record(kit, serial, buyer, day, price, now);
        return new Purchase(Result.OK, serial, price);
    }

    private void record(String kit, int serial, UUID buyer, long day, long price, long now) {
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT INTO kit_sales VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, kit);
                ps.setInt(2, serial);
                ps.setString(3, buyer.toString());
                ps.setLong(4, day);
                ps.setLong(5, price);
                ps.setLong(6, now);
                ps.executeUpdate();
            }
        });
    }

    /** An admin's free copy: takes the next serial but no stock and no day's limit. Returns the serial. */
    public synchronized int grant(UUID to, String kit, long now) {
        int serial = serials.getOrDefault(kit, 0) + 1;
        serials.put(kit, serial);
        sales.add(new Sale(kit, to, -1));
        record(kit, serial, to, -1, 0, now);
        return serial;
    }

    /** Forgets every copy of a kit ever sold or given, so the next one is #1 again. Copies already handed out keep their serial. Returns how many were forgotten. */
    public synchronized int clear(String kit) {
        int count = (int) sales.stream().filter(s -> s.kit().equals(kit)).count();
        sales.removeIf(s -> s.kit().equals(kit));
        serials.remove(kit);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM kit_sales WHERE kit = ?")) {
                ps.setString(1, kit);
                ps.executeUpdate();
            }
        });
        return count;
    }

    /** Adds copies to a Legendary kit's stock. Returns the new stock. */
    public synchronized int restock(String kit, int amount) {
        int stock = legendaryStock(kit) + amount;
        setStock(kit, stock);
        return stock;
    }

    private void setStock(String kit, int stock) {
        legendaryStock.put(kit, stock);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO kit_stock VALUES (?, ?)")) {
                ps.setString(1, kit);
                ps.setInt(2, stock);
                ps.executeUpdate();
            }
        });
    }
}
