package com.saltgranule.smpcore.orders;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Buy orders: "I'll pay $X each for N of an item". The full price is taken from the buyer when the order is made
 * (escrow). Sellers deliver items and are paid from it straight away; delivered items wait in the order until the
 * buyer collects them. Cancelling or expiring refunds the money for the part nobody delivered. No Bukkit here.
 */
public final class OrderStore {

    public enum Result { OK, LIMIT, NO_MONEY, TOO_CHEAP, GONE, OWN_ORDER }

    public record Settings(int maxOrders, long minPrice, int maxAmount, double taxRate, long durationMs) { }

    public static final class Order {
        public final int id;
        public final UUID buyer;
        public final String item;
        public final int amount;
        public final long priceEach;
        public final long expires;
        int filled, collected;
        boolean open;

        Order(int id, UUID buyer, String item, int amount, long priceEach, long expires, int filled, int collected, boolean open) {
            this.id = id;
            this.buyer = buyer;
            this.item = item;
            this.amount = amount;
            this.priceEach = priceEach;
            this.expires = expires;
            this.filled = filled;
            this.collected = collected;
            this.open = open;
        }

        public int remaining() { return open ? amount - filled : 0; }
        public int filled() { return filled; }
        public int waiting() { return filled - collected; }
        public boolean open() { return open; }
    }

    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final Map<Integer, Order> orders = new LinkedHashMap<>();
    private int nextId = 1;

    public OrderStore(Database db, EconomyService economy, Settings settings) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS buy_orders (id INTEGER PRIMARY KEY, buyer TEXT NOT NULL, item TEXT NOT NULL,"
                        + " amount INTEGER NOT NULL, price INTEGER NOT NULL, expires INTEGER NOT NULL, filled INTEGER NOT NULL,"
                        + " collected INTEGER NOT NULL, open INTEGER NOT NULL)");
                try (var rs = st.executeQuery("SELECT id, buyer, item, amount, price, expires, filled, collected, open FROM buy_orders ORDER BY id")) {
                    while (rs.next()) {
                        var o = new Order(rs.getInt(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getInt(4), rs.getLong(5),
                                rs.getLong(6), rs.getInt(7), rs.getInt(8), rs.getBoolean(9));
                        orders.put(o.id, o);
                        nextId = Math.max(nextId, o.id + 1);
                    }
                }
            }
        });
    }

    public long tax(long payout) {
        return Math.round(payout * settings.taxRate());
    }

    /** Open orders anyone can fill, best price first. */
    public synchronized List<Order> open(long now) {
        return orders.values().stream().filter(o -> o.open && o.expires > now)
                .sorted(Comparator.comparingLong((Order o) -> -o.priceEach).thenComparingInt(o -> o.id)).toList();
    }

    /** The buyer's orders that are still open or have items to collect. */
    public synchronized List<Order> mine(UUID buyer) {
        return orders.values().stream().filter(o -> o.buyer.equals(buyer)).toList();
    }

    public synchronized Order get(int id) {
        return orders.get(id);
    }

    /** Takes amount × price from the buyer and opens the order. */
    public synchronized Result create(UUID buyer, String item, int amount, long priceEach, long now) {
        if (priceEach < settings.minPrice()) return Result.TOO_CHEAP;
        if (amount < 1 || amount > settings.maxAmount()) throw new IllegalArgumentException("amount");
        if (orders.values().stream().filter(o -> o.buyer.equals(buyer) && o.open).count() >= settings.maxOrders()) return Result.LIMIT;
        long total;
        try {
            total = Math.multiplyExact(priceEach, amount);
        } catch (ArithmeticException e) {
            return Result.NO_MONEY;
        }
        int id = nextId;
        if (!economy.withdraw(buyer, total, "buy order #" + id + ": " + amount + " " + item)) return Result.NO_MONEY;
        nextId++;
        var o = new Order(id, buyer, item, amount, priceEach, now + settings.durationMs(), 0, 0, true);
        orders.put(id, o);
        save(o);
        return Result.OK;
    }

    /**
     * Delivers up to {@code count} items to an order and pays the seller from escrow (minus tax).
     * Returns how many were accepted (0 if the order is gone, full, expired or the seller's own).
     */
    public synchronized int fill(int id, UUID seller, int count, long now) {
        Order o = orders.get(id);
        if (o == null || !o.open || o.expires <= now || o.buyer.equals(seller) || count <= 0) return 0;
        int n = Math.min(count, o.remaining());
        long payout = o.priceEach * n;
        long net = payout - tax(payout);
        if (net > 0 && !economy.deposit(seller, net, "buy order #" + id + ": delivered " + n + " " + o.item)) return 0;
        o.filled += n;
        if (o.filled == o.amount) o.open = false;
        save(o);
        return n;
    }

    /** Hands the buyer up to {@code space} delivered items. Returns how many to give. */
    public synchronized int collect(int id, UUID buyer, int space) {
        Order o = orders.get(id);
        if (o == null || !o.buyer.equals(buyer)) return 0;
        int n = Math.min(space, o.waiting());
        if (n <= 0) return 0;
        o.collected += n;
        save(o);
        return n;
    }

    /** Closes an order and refunds the undelivered part. Delivered items stay collectable. */
    public synchronized Result cancel(int id, UUID buyer) {
        Order o = orders.get(id);
        if (o == null || !o.buyer.equals(buyer) || !o.open) return Result.GONE;
        close(o, "cancelled");
        return Result.OK;
    }

    /** Closes and refunds every open order past its expiry. Returns the expired orders. */
    public synchronized List<Order> expire(long now) {
        var expired = new ArrayList<Order>();
        for (Order o : orders.values()) {
            if (o.open && o.expires <= now) {
                close(o, "expired");
                expired.add(o);
            }
        }
        return expired;
    }

    private void close(Order o, String why) {
        long refund = o.priceEach * (o.amount - o.filled);
        o.open = false;
        if (refund > 0) economy.deposit(o.buyer, refund, "buy order #" + o.id + " " + why + ": refund");
        save(o);
    }

    /** Saves the order, or deletes it once it's closed and everything has been collected. */
    private void save(Order o) {
        boolean done = !o.open && o.waiting() == 0;
        if (done) orders.remove(o.id);
        int filled = o.filled, collected = o.collected;
        boolean open = o.open;
        db.write(conn -> {
            if (done) {
                try (var ps = conn.prepareStatement("DELETE FROM buy_orders WHERE id = ?")) {
                    ps.setInt(1, o.id);
                    ps.executeUpdate();
                }
                return;
            }
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO buy_orders VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setInt(1, o.id);
                ps.setString(2, o.buyer.toString());
                ps.setString(3, o.item);
                ps.setInt(4, o.amount);
                ps.setLong(5, o.priceEach);
                ps.setLong(6, o.expires);
                ps.setInt(7, filled);
                ps.setInt(8, collected);
                ps.setBoolean(9, open);
                ps.executeUpdate();
            }
        });
    }
}
