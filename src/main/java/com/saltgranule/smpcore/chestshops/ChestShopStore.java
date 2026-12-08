package com.saltgranule.smpcore.chestshops;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Chest shops: where they are, what they trade, and the money side of a trade (with tax). Items are moved by
 * the caller on the main thread, right after {@link #pay} succeeds. No Bukkit here: the item is stored as bytes.
 */
public final class ChestShopStore {

    public record Key(String world, int x, int y, int z) { }

    /** {@code selling}: players buy from the chest. Otherwise the shop buys: players sell into it and the owner pays. */
    public record Shop(int id, UUID owner, Key chest, Key sign, byte[] item, int amount, long price, boolean selling) { }

    public record Settings(int maxShops, double tax, long minPrice) { }

    public enum Result { OK, TOO_MANY, PRICE_TOO_LOW, BAD_AMOUNT, ALREADY_A_SHOP }

    /** What an owner's shops did while they were offline: money earned from sales, money spent buying. */
    public record Away(long earned, int sales, long spent, int buys) {
        Away plus(Away o) {
            return new Away(earned + o.earned, sales + o.sales, spent + o.spent, buys + o.buys);
        }
    }

    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final Map<Key, Shop> byBlock = new HashMap<>(); // both the chest and the sign
    private final Map<Integer, Shop> byId = new HashMap<>();
    private final Map<UUID, Away> away = new HashMap<>();
    private int nextId = 1;

    public ChestShopStore(Database db, EconomyService economy, Settings settings) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS chest_shops (id INTEGER PRIMARY KEY, owner TEXT NOT NULL, world TEXT NOT NULL,"
                        + " x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, sx INTEGER NOT NULL, sy INTEGER NOT NULL, sz INTEGER NOT NULL,"
                        + " item BLOB NOT NULL, amount INTEGER NOT NULL, price INTEGER NOT NULL, selling INTEGER NOT NULL, created INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS chest_shop_away (owner TEXT PRIMARY KEY, earned INTEGER NOT NULL, sales INTEGER NOT NULL,"
                        + " spent INTEGER NOT NULL, buys INTEGER NOT NULL)");
                try (var rs = st.executeQuery("SELECT owner, earned, sales, spent, buys FROM chest_shop_away")) {
                    while (rs.next()) away.put(UUID.fromString(rs.getString(1)), new Away(rs.getLong(2), rs.getInt(3), rs.getLong(4), rs.getInt(5)));
                }
                try (var rs = st.executeQuery("SELECT id, owner, world, x, y, z, sx, sy, sz, item, amount, price, selling FROM chest_shops")) {
                    while (rs.next()) {
                        String world = rs.getString(3);
                        add(new Shop(rs.getInt(1), UUID.fromString(rs.getString(2)), new Key(world, rs.getInt(4), rs.getInt(5), rs.getInt(6)),
                                new Key(world, rs.getInt(7), rs.getInt(8), rs.getInt(9)), rs.getBytes(10), rs.getInt(11), rs.getLong(12), rs.getInt(13) != 0));
                    }
                }
            }
        });
    }

    private void add(Shop shop) {
        byId.put(shop.id(), shop);
        byBlock.put(shop.chest(), shop);
        byBlock.put(shop.sign(), shop);
        nextId = Math.max(nextId, shop.id() + 1);
    }

    public synchronized Shop at(Key block) {
        return byBlock.get(block);
    }

    public synchronized List<Shop> all() {
        return List.copyOf(byId.values());
    }

    public synchronized List<Shop> owned(UUID owner) {
        return byId.values().stream().filter(s -> s.owner().equals(owner)).sorted((a, b) -> a.id() - b.id()).toList();
    }

    public Settings settings() {
        return settings;
    }

    /** Checks the limits, then saves the shop. {@code created} is set only on OK. */
    public synchronized Result create(UUID owner, Key chest, Key sign, byte[] item, int amount, long price, boolean selling, List<Shop> created) {
        if (byBlock.containsKey(chest) || byBlock.containsKey(sign)) return Result.ALREADY_A_SHOP;
        if (owned(owner).size() >= settings.maxShops()) return Result.TOO_MANY;
        if (amount < 1 || amount > 64) return Result.BAD_AMOUNT;
        if (price < settings.minPrice()) return Result.PRICE_TOO_LOW;
        var shop = new Shop(nextId, owner, chest, sign, item, amount, price, selling);
        add(shop);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT INTO chest_shops VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setInt(1, shop.id());
                ps.setString(2, owner.toString());
                ps.setString(3, chest.world());
                ps.setInt(4, chest.x());
                ps.setInt(5, chest.y());
                ps.setInt(6, chest.z());
                ps.setInt(7, sign.x());
                ps.setInt(8, sign.y());
                ps.setInt(9, sign.z());
                ps.setBytes(10, item);
                ps.setInt(11, amount);
                ps.setLong(12, price);
                ps.setInt(13, selling ? 1 : 0);
                ps.setLong(14, System.currentTimeMillis());
                ps.executeUpdate();
            }
        });
        created.add(shop);
        return Result.OK;
    }

    public synchronized void remove(Shop shop) {
        if (byId.remove(shop.id()) == null) return;
        byBlock.remove(shop.chest());
        byBlock.remove(shop.sign());
        db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM chest_shops WHERE id = ?")) {
                ps.setInt(1, shop.id());
                ps.executeUpdate();
            }
        });
    }

    public long tax(long cost) {
        return Math.round(cost * settings.tax());
    }

    /**
     * The money side of {@code trades} trades: a selling shop's customer pays the owner, a buying shop's owner pays
     * the customer, minus tax either way. False (and nothing moved) if the payer can't afford it.
     */
    public boolean pay(Shop shop, UUID customer, int trades, String what) {
        long cost;
        try {
            cost = Math.multiplyExact(shop.price(), (long) trades);
        } catch (ArithmeticException overflow) {
            return false;
        }
        String note = "chestshop #" + shop.id() + " " + what;
        return shop.selling() ? economy.transfer(customer, shop.owner(), cost, tax(cost), note)
                : economy.transfer(shop.owner(), customer, cost, tax(cost), note);
    }

    /** Adds a trade made while the owner was offline to what they're told on their next join. */
    public synchronized void addAway(UUID owner, Away trade) {
        Away total = away.merge(owner, trade, Away::plus);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO chest_shop_away VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, owner.toString());
                ps.setLong(2, total.earned());
                ps.setInt(3, total.sales());
                ps.setLong(4, total.spent());
                ps.setInt(5, total.buys());
                ps.executeUpdate();
            }
        });
    }

    /** What happened while the owner was away, or null; cleared once taken. */
    public synchronized Away takeAway(UUID owner) {
        Away total = away.remove(owner);
        if (total != null) db.write(conn -> {
            try (var ps = conn.prepareStatement("DELETE FROM chest_shop_away WHERE owner = ?")) {
                ps.setString(1, owner.toString());
                ps.executeUpdate();
            }
        });
        return total;
    }

    /** Shops whose item matches, cheapest per item first. */
    public synchronized List<Shop> find(java.util.function.Predicate<Shop> matches) {
        var list = new ArrayList<>(byId.values().stream().filter(matches).toList());
        list.sort((a, b) -> Double.compare((double) a.price() / a.amount(), (double) b.price() / b.amount()));
        return list;
    }
}
